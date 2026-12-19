package com.voyagersquare.vhssh1.record

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import com.voyagersquare.vhssh1.VhsSettings
import com.voyagersquare.vhssh1.audio.VhsAudioDsp
import java.io.File
import java.io.FileInputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hardware H.264 video + processed AAC audio recorder writing exact 4:3 VHS MP4 files
 * into Movies/VHS via MediaStore.
 */
class VhsRecorder(
    private val context: Context,
    private val settingsProvider: () -> VhsSettings,
    private val isZoomMotorActiveProvider: () -> Boolean = { false },
    private val onSaved: (String) -> Unit,
    private val onError: (String) -> Unit
) {
    private var videoEncoder: MediaCodec? = null
    private var videoInputSurface: Surface? = null
    private var audioEncoder: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var muxer: MediaMuxer? = null

    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var expectedTracks = 1
    private var muxerStarted = false
    private val muxerLock = Any()

    private val isRecording = AtomicBoolean(false)
    private var videoDrainThread: Thread? = null
    private var audioThread: Thread? = null

    private var tempOutputFile: File? = null
    private var outputDisplayName: String = "VHS_clip.mp4"
    private var recordAudioEnabled = false

    val inputSurface: Surface?
        get() = videoInputSurface

    var width: Int = 960
        private set
    var height: Int = 720
        private set

    @SuppressLint("MissingPermission")
    fun start(settings: VhsSettings, withAudio: Boolean): Boolean {
        if (isRecording.get()) return false

        val std = settings.tvStandard
        val speed = settings.tapeSpeed
        width = std.encodeWidth
        height = std.encodeHeight
        recordAudioEnabled = withAudio
        expectedTracks = if (withAudio) 2 else 1
        videoTrackIndex = -1
        audioTrackIndex = -1
        muxerStarted = false

        val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
        val yearTag = settings.effectiveYear()
        outputDisplayName = "VHS_${std.label}_${speed.label}_${yearTag}_${timestamp}.mp4"
        tempOutputFile = File(context.cacheDir, outputDisplayName)

        try {
            // 1. Setup H.264 video encoder with Surface input
            val vFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, speed.videoBitrateBps)
                setInteger(MediaFormat.KEY_FRAME_RATE, std.fallbackFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            }
            val vEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            vEnc.configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            videoInputSurface = vEnc.createInputSurface()
            vEnc.start()
            videoEncoder = vEnc

            // 2. Setup AAC audio encoder + AudioRecord if permission granted
            if (withAudio) {
                val sampleRate = 48_000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                val rec = AudioRecord(
                    MediaRecorder.AudioSource.CAMCORDER,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
                if (rec.state != AudioRecord.STATE_INITIALIZED) {
                    rec.release()
                    recordAudioEnabled = false
                    expectedTracks = 1
                    Log.w(TAG, "AudioRecord failed to initialize; continuing video-only")
                } else {
                    val aFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                        setInteger(MediaFormat.KEY_BIT_RATE, if (speed.audioMono) 64_000 else 96_000)
                        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
                    }
                    val aEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                    aEnc.configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    aEnc.start()
                    audioEncoder = aEnc
                    audioRecord = rec
                }
            }

            // 3. Setup MediaMuxer
            muxer = MediaMuxer(tempOutputFile!!.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            isRecording.set(true)

            videoDrainThread = Thread({ drainVideoLoop() }, "VhsVideoDrain").apply { start() }
            if (recordAudioEnabled && audioEncoder != null && audioRecord != null) {
                audioThread = Thread({ audioLoop() }, "VhsAudioLoop").apply { start() }
            }
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed starting VhsRecorder", e)
            cleanupResources()
            onError("Greška kod pokretanja snimanja: ${e.message}")
            return false
        }
    }

    fun stop() {
        if (!isRecording.getAndSet(false)) return

        try {
            videoEncoder?.signalEndOfInputStream()
        } catch (e: Exception) {
            Log.w(TAG, "signalEndOfInputStream failed", e)
        }

        try {
            videoDrainThread?.join(2500)
            audioThread?.join(2500)
        } catch (_: InterruptedException) {
        }
        videoDrainThread = null
        audioThread = null

        val fileToPublish = tempOutputFile
        val displayName = outputDisplayName
        val didStart = muxerStarted

        cleanupResources()

        if (didStart && fileToPublish != null && fileToPublish.exists() && fileToPublish.length() > 1024L) {
            publishToMediaStore(fileToPublish, displayName)
        } else {
            fileToPublish?.delete()
            onError("Snimka je prekratka ili prazna.")
        }
    }

    private fun drainVideoLoop() {
        val enc = videoEncoder ?: return
        val info = MediaCodec.BufferInfo()
        while (true) {
            val outIndex = try {
                enc.dequeueOutputBuffer(info, 10_000L)
            } catch (e: Exception) {
                Log.w(TAG, "Video dequeue error", e)
                break
            }

            when {
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (!muxerStarted) {
                            videoTrackIndex = muxer!!.addTrack(enc.outputFormat)
                            maybeStartMuxerLocked()
                        }
                    }
                }
                outIndex >= 0 -> {
                    val data = enc.getOutputBuffer(outIndex)
                    if (data != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        synchronized(muxerLock) {
                            if (muxerStarted && videoTrackIndex >= 0) {
                                data.position(info.offset)
                                data.limit(info.offset + info.size)
                                muxer?.writeSampleData(videoTrackIndex, data, info)
                            }
                        }
                    }
                    enc.releaseOutputBuffer(outIndex, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
                else -> {
                    if (!isRecording.get()) {
                        // Continue draining until EOS arrives
                    }
                }
            }
        }
    }

    private fun audioLoop() {
        val rec = audioRecord ?: return
        val enc = audioEncoder ?: return
        val sampleRate = 48_000
        val dsp = VhsAudioDsp(sampleRate).apply { triggerRecClick() }
        val pcmChunk = ShortArray(1024)
        val byteChunk = ByteArray(pcmChunk.size * 2)
        val info = MediaCodec.BufferInfo()
        var totalSamples = 0L

        try {
            rec.startRecording()
            while (isRecording.get()) {
                val read = rec.read(pcmChunk, 0, pcmChunk.size)
                if (read > 0) {
                    val cur = settingsProvider()
                    dsp.processInPlace(
                        samples = pcmChunk,
                        count = read,
                        speed = cur.tapeSpeed,
                        tracking = cur.tracking,
                        format = cur.tapeFormat,
                        zoomMotorActive = cur.zoomMotorSoundEnabled && isZoomMotorActiveProvider()
                    )
                    // Convert processed Short PCM -> Little Endian ByteArray
                    for (i in 0 until read) {
                        val s = pcmChunk[i].toInt()
                        byteChunk[i * 2] = (s and 0xFF).toByte()
                        byteChunk[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                    }
                    val inIdx = enc.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = enc.getInputBuffer(inIdx)
                        inBuf?.clear()
                        inBuf?.put(byteChunk, 0, read * 2)
                        val ptsUs = totalSamples * 1_000_000L / sampleRate
                        totalSamples += read
                        enc.queueInputBuffer(inIdx, 0, read * 2, ptsUs, 0)
                    }
                }
                drainAudioEncoder(enc, info)
            }

            // Send EOS
            val eosIdx = enc.dequeueInputBuffer(10_000L)
            if (eosIdx >= 0) {
                val ptsUs = totalSamples * 1_000_000L / sampleRate
                enc.queueInputBuffer(eosIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            var eosWait = 0
            while (eosWait < 40) {
                if (drainAudioEncoder(enc, info)) break
                eosWait++
            }
        } catch (e: Exception) {
            Log.e(TAG, "Audio loop failed", e)
        } finally {
            try {
                rec.stop()
            } catch (_: Exception) {
            }
        }
    }

    private fun drainAudioEncoder(enc: MediaCodec, info: MediaCodec.BufferInfo): Boolean {
        while (true) {
            val outIdx = enc.dequeueOutputBuffer(info, 2_000L)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (!muxerStarted) {
                            audioTrackIndex = muxer!!.addTrack(enc.outputFormat)
                            maybeStartMuxerLocked()
                        }
                    }
                }
                outIdx >= 0 -> {
                    val data = enc.getOutputBuffer(outIdx)
                    if (data != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        synchronized(muxerLock) {
                            if (muxerStarted && audioTrackIndex >= 0) {
                                data.position(info.offset)
                                data.limit(info.offset + info.size)
                                muxer?.writeSampleData(audioTrackIndex, data, info)
                            }
                        }
                    }
                    enc.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        return true
                    }
                }
                else -> return false
            }
        }
    }

    private fun maybeStartMuxerLocked() {
        val readyTracks = (if (videoTrackIndex >= 0) 1 else 0) + (if (audioTrackIndex >= 0) 1 else 0)
        if (!muxerStarted && readyTracks >= expectedTracks) {
            muxer?.start()
            muxerStarted = true
            try {
                val bundle = android.os.Bundle().apply {
                    putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
                }
                videoEncoder?.setParameters(bundle)
            } catch (_: Exception) {
            }
            Log.i(TAG, "MediaMuxer started ($readyTracks tracks)")
        }
    }

    private fun publishToMediaStore(source: File, displayName: String) {
        try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_MOVIES}/VHS"
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(source).use { input ->
                        input.copyTo(out)
                    }
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                onSaved(displayName)
            } else {
                onError("Nije moguće spremiti snimku u galeriju.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed saving video to MediaStore", e)
            onError("Greška spremanja: ${e.message}")
        } finally {
            source.delete()
        }
    }

    private fun cleanupResources() {
        try {
            if (muxerStarted) {
                muxer?.stop()
            }
        } catch (e: Exception) {
            Log.w(TAG, "muxer stop error", e)
        }
        try {
            muxer?.release()
        } catch (_: Exception) {
        }
        muxer = null
        muxerStarted = false

        try {
            videoEncoder?.stop()
        } catch (_: Exception) {
        }
        try {
            videoEncoder?.release()
        } catch (_: Exception) {
        }
        videoEncoder = null

        videoInputSurface?.release()
        videoInputSurface = null

        try {
            audioEncoder?.stop()
        } catch (_: Exception) {
        }
        try {
            audioEncoder?.release()
        } catch (_: Exception) {
        }
        audioEncoder = null

        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
    }

    companion object {
        private const val TAG = "VhsRecorder"
    }
}
