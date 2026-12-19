package com.voyagersquare.vhssh1.gl

/**
 * Authentic multi-pass GLSL ES 3.0 shader pipeline replicating real 1990s CCD camcorder
 * optics + helical-scan VHS magnetic tape physics (YIQ chroma bleed, delay, ringing,
 * field-weave interlacing, time-base jitter, head-switching noise, oxide dropouts,
 * CCD vertical smear, and tracking bands).
 */
object VhsShaders {

    const val FULLSCREEN_VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aTexCoord;
out vec2 vTexCoord;
void main() {
    gl_Position = vec4(aPosition, 0.0, 1.0);
    vTexCoord = aTexCoord;
}
"""

    /**
     * PASS 1: Sensor & Optics capture (OES Camera -> 4:3 SD FBO)
     * Applies aspect-preserving crop, subtle optical chromatic aberration, CCD vertical smear
     * on bright highlights, analog black lift & soft highlight roll-off, and mild vignette.
     */
    const val PASS1_CCD_CAPTURE_FRAG = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform samplerExternalOES uCameraTex;
uniform mat4 uTexMatrix;
uniform vec2 uCropScale;    // aspect-correct 4:3 center crop
uniform vec2 uTexelSize;    // 1.0 / fboSize
uniform float uMirrorX;     // 1.0 for front selfie camera
uniform float uUvRotRad;    // CCW rotation angle in radians matching Camera2 sensor orientation

vec2 toCameraUv(vec2 uv) {
    vec2 p = uv;
    if (uMirrorX > 0.5) {
        p.x = 1.0 - p.x;
    }
    vec2 centered = (p - 0.5) * uCropScale;
    float c = cos(uUvRotRad);
    float s = sin(uUvRotRad);
    vec2 rotated = vec2(centered.x * c - centered.y * s, centered.x * s + centered.y * c) + 0.5;
    return (uTexMatrix * vec4(rotated, 0.0, 1.0)).xy;
}

float luma(vec3 c) {
    return dot(c, vec3(0.299, 0.587, 0.114));
}

void main() {
    vec2 uv = vTexCoord;
    // Slight barrel lens softness / chromatic aberration toward corners
    vec2 d = uv - 0.5;
    float r2 = dot(d, d);
    vec2 caOffset = d * r2 * 0.011;

    float r = texture(uCameraTex, toCameraUv(uv + caOffset)).r;
    vec3 center = texture(uCameraTex, toCameraUv(uv)).rgb;
    float b = texture(uCameraTex, toCameraUv(uv - caOffset)).b;
    vec3 col = vec3(r, center.g, b);

    // Classic 90s CCD vertical smear (bright lights bleed a faint column vertically)
    float smear = 0.0;
    vec3 smearColor = vec3(0.0);
    for (int i = -6; i <= 6; i++) {
        if (i == 0) continue;
        float wy = float(i) * 0.068;
        vec2 suv = clamp(vec2(uv.x, uv.y + wy), 0.0, 1.0);
        vec3 sc = texture(uCameraTex, toCameraUv(suv)).rgb;
        float excess = max(luma(sc) - 0.87, 0.0);
        float w = 1.0 - abs(float(i)) / 7.5;
        smearColor += sc * excess * w;
        smear += excess * w;
    }
    col += smearColor * 0.085 + vec3(smear * 0.015);

    // Mild optical bloom/halation around bright areas
    vec3 bloom = vec3(0.0);
    float o = 2.5;
    bloom += texture(uCameraTex, toCameraUv(uv + vec2( o,  0.0) * uTexelSize)).rgb;
    bloom += texture(uCameraTex, toCameraUv(uv + vec2(-o,  0.0) * uTexelSize)).rgb;
    bloom += texture(uCameraTex, toCameraUv(uv + vec2( 0.0,  o) * uTexelSize)).rgb;
    bloom += texture(uCameraTex, toCameraUv(uv + vec2( 0.0, -o) * uTexelSize)).rgb;
    bloom *= 0.25;
    vec3 halation = max(bloom - vec3(0.68), vec3(0.0)) * vec3(1.15, 0.92, 0.85);
    col += halation * 0.36;

    // Slight old CCD tone response: lifted milky blacks, softer highlight roll-off
    col = col / (vec3(1.0) + max(col - 0.65, 0.0) * 0.38);
    col = mix(vec3(0.032, 0.030, 0.038), vec3(0.96, 0.95, 0.93), pow(clamp(col, 0.0, 1.0), vec3(0.96)));

    // Subtle vintage camcorder lens vignette
    float vig = 1.0 - smoothstep(0.28, 0.86, r2 * 1.45);
    col *= mix(0.84, 1.0, vig);

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""

    /**
     * PASS 2: True Interlace field-weave + OSD burn-in.
     * Burns the bitmap camcorder OSD directly into the video signal BEFORE YIQ chroma
     * modulation so the white/red OSD characters bleed and ring like real VHS footage.
     */
    const val PASS2_INTERLACE_OSD_FRAG = """#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uCurrentFrame;
uniform sampler2D uPrevFrame;
uniform sampler2D uOsdTex;
uniform float uFieldParity;     // 0.0 or 1.0 alternating each field
uniform float uScanlines;       // 576.0 (PAL) or 480.0 (NTSC)
uniform float uOsdEnabled;      // 1.0 if OSD or Date texture has content

void main() {
    vec2 uv = vTexCoord;
    float lineIndex = floor(uv.y * uScanlines);
    float isOdd = mod(lineIndex, 2.0);

    // Interlace weave: blend current field with previous field on opposite scanlines
    vec3 curr = texture(uCurrentFrame, uv).rgb;
    vec3 prev = texture(uPrevFrame, uv).rgb;
    vec3 col = (abs(isOdd - uFieldParity) < 0.5) ? curr : mix(prev, curr, 0.18);

    // Subtle vertical field line shimmer (CRT / interlaced softness)
    float scanDark = (abs(isOdd - uFieldParity) < 0.5) ? 1.0 : 0.965;
    col *= scanDark;

    // Burn-in camcorder OSD directly into the analog signal (flip Y for Android Bitmap coords)
    if (uOsdEnabled > 0.5) {
        vec4 osd = texture(uOsdTex, vec2(uv.x, 1.0 - uv.y));
        col = mix(col, osd.rgb, osd.a);
    }

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""

    /**
     * PASS 3: Helical-scan VHS composite YIQ degradation
     * - Time-base jitter per scanline
     * - Head-switching noise bar on bottom 7-11 scanlines
     * - Tracking static bands (user Tracking wheel + REC/STOP transient burst)
     * - Horizontal oxide dropouts
     * - YIQ color space: bandlimited luma + analog ringing/halo, wide blurred & shifted chroma
     * - Separate luma grain & low-frequency blotchy chroma noise (heavier in dark shadows)
     * - Subtle PAL/NTSC subcarrier dot crawl
     */
    const val PASS3_VHS_COMPOSITE_FRAG = """#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uSignalTex;
uniform vec2 uResolution;
uniform float uTime;
uniform float uLumaBlurPx;
uniform float uChromaBlurPx;
uniform float uChromaShiftPx;
uniform float uRinging;
uniform float uLumaNoise;
uniform float uChromaNoise;
uniform float uLineJitterPx;
uniform float uDropoutRate;
uniform float uSaturation;
uniform float uTracking;        // -1..1 (0 = clean)
uniform float uGlitchBurst;     // 0..1 on REC/STOP press
uniform float uSubcarrierFreq;  // 4.4336 PAL / 3.5795 NTSC
uniform float uChromaHueTint;   // 0.0 PAL / small shift NTSC

float hash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}

float hash21(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise1(float x) {
    float i = floor(x);
    float f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(hash11(i), hash11(i + 1.0), f);
}

float noise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

vec3 rgbToYiq(vec3 c) {
    return vec3(
        dot(c, vec3(0.299,  0.587,  0.114)),
        dot(c, vec3(0.596, -0.274, -0.322)),
        dot(c, vec3(0.211, -0.523,  0.312))
    );
}

vec3 yiqToRgb(vec3 yiq) {
    return vec3(
        dot(yiq, vec3(1.0,  0.956,  0.621)),
        dot(yiq, vec3(1.0, -0.272, -0.647)),
        dot(yiq, vec3(1.0, -1.106,  1.703))
    );
}

vec2 rotHue(vec2 iq, float angle) {
    float s = sin(angle);
    float c = cos(angle);
    return vec2(iq.x * c - iq.y * s, iq.x * s + iq.y * c);
}

void main() {
    vec2 texel = 1.0 / uResolution;
    vec2 uv = vTexCoord;
    float lineY = floor(uv.y * uResolution.y);
    float trackAmt = abs(uTracking);
    float burst = clamp(uGlitchBurst, 0.0, 1.0);

    // 1. Time-base jitter (missing TBC horizontal wobble per scanline)
    float jitterBase = (hash21(vec2(lineY * 0.73, floor(uTime * 29.0))) - 0.5) * 2.0;
    float slowWave = sin(uv.y * 19.0 + uTime * 3.1) * 0.45 +
                     sin(uv.y * 47.0 - uTime * 6.7) * 0.25;
    float jitterPx = (jitterBase * 0.55 + slowWave * 0.45) * uLineJitterPx;

    // Amplify wobble when tracking is off or during REC/STOP burst
    float trackingBandPos = fract(uTime * (uTracking >= 0.0 ? 0.35 : -0.35) + 0.15);
    float distToBand = min(abs(uv.y - trackingBandPos), 1.0 - abs(uv.y - trackingBandPos));
    float bandMask = smoothstep(0.14 + trackAmt * 0.12, 0.0, distToBand) * smoothstep(0.03, 0.25, trackAmt);
    float bandMask2 = smoothstep(0.09, 0.0, abs(uv.y - fract(trackingBandPos + 0.52))) * smoothstep(0.32, 0.85, trackAmt);
    float totalTrackingNoise = clamp(bandMask + bandMask2 * 0.85 + burst * 0.75, 0.0, 1.0);

    jitterPx += totalTrackingNoise * (sin(uv.y * 95.0 + uTime * 42.0) * 9.0 + jitterBase * 7.0);

    // 2. Head-switching noise on bottom 8-12 scanlines (uv.y near 0.0 in OpenGL coords)
    float hsLines = 8.5 + 2.5 * sin(uTime * 11.0);
    float hsHeight = hsLines * texel.y;
    float hsMask = 0.0;
    if (uv.y < hsHeight) {
        hsMask = smoothstep(hsHeight, hsHeight * 0.15, uv.y);
        float tear = (1.0 - uv.y / hsHeight);
        float hsShift = (0.012 + 0.022 * tear * tear) + (hash21(vec2(lineY, floor(uTime * 50.0))) - 0.3) * 0.012;
        uv.x += hsShift;
    }

    // Apply scanline jitter + vertical roll jump on heavy REC/STOP burst
    uv.x += jitterPx * texel.x;
    if (burst > 0.01) {
        uv.y = fract(uv.y + (hash11(floor(uTime * 40.0)) - 0.5) * burst * 0.08);
    }
    uv.x = clamp(uv.x, 0.0, 1.0);
    uv.y = clamp(uv.y, 0.0, 1.0);

    // 3. YIQ horizontal filtering:
    //    - Luma (Y): moderate blur (~240 TVL) + analog sharpening overshoot (halo/ringing)
    //    - Chroma (I, Q): heavy horizontal blur + delayed shift to the right (classic VHS bleed)
    float ySum = 0.0;
    float yW = 0.0;
    vec2 iqSum = vec2(0.0);
    float iqW = 0.0;

    float lb = uLumaBlurPx;
    float cb = uChromaBlurPx;
    float cShift = (uChromaShiftPx + totalTrackingNoise * 3.0) * texel.x;

    // 7-tap luma horizontal low-pass
    for (int i = -3; i <= 3; i++) {
        float fi = float(i);
        float w = exp(-0.28 * fi * fi);
        vec2 suv = vec2(clamp(uv.x + fi * lb * 0.45 * texel.x, 0.0, 1.0), uv.y);
        float yy = rgbToYiq(texture(uSignalTex, suv).rgb).x;
        ySum += yy * w;
        yW += w;
    }
    float Y = ySum / yW;

    // Analog edge enhancement halo / ringing (dark/light shadow around high-contrast vertical edges)
    vec3 ringLeft  = rgbToYiq(texture(uSignalTex, vec2(clamp(uv.x - (2.4 + lb * 0.6) * texel.x, 0.0, 1.0), uv.y)).rgb);
    vec3 ringRight = rgbToYiq(texture(uSignalTex, vec2(clamp(uv.x + (2.4 + lb * 0.6) * texel.x, 0.0, 1.0), uv.y)).rgb);
    vec3 ringCenter = rgbToYiq(texture(uSignalTex, uv).rgb);
    float ringDelta = (ringCenter.x - 0.5 * (ringLeft.x + ringRight.x));
    Y += clamp(ringDelta * uRinging, -0.14, 0.14);

    // 9-tap heavy chroma horizontal smear + slight vertical bleed (PAL/VHS 1-line chroma average!)
    for (int i = -4; i <= 4; i++) {
        float fi = float(i);
        float w = exp(-0.18 * fi * fi);
        vec2 cuv = vec2(clamp(uv.x - cShift + fi * cb * 0.28 * texel.x, 0.0, 1.0), uv.y);
        vec2 iqSample = rgbToYiq(texture(uSignalTex, cuv).rgb).yz;
        // Blend previous scanline chroma (real VHS vertical chroma softening / PAL delay line)
        vec2 cuvDown = vec2(cuv.x, clamp(uv.y - texel.y, 0.0, 1.0));
        iqSample = mix(iqSample, rgbToYiq(texture(uSignalTex, cuvDown).rgb).yz, 0.32);
        iqSum += iqSample * w;
        iqW += w;
    }
    vec2 IQ = iqSum / iqW;

    // Subtle hue drift / NTSC tint + saturation reduction
    IQ = rotHue(IQ, uChromaHueTint + (noise1(uTime * 0.7 + uv.y * 2.5) - 0.5) * 0.05);
    IQ *= uSaturation;

    // Slight subcarrier dot crawl shimmer along vertical transitions
    float edgeStrength = clamp(abs(ringLeft.x - ringRight.x) * 3.5, 0.0, 1.0);
    float crawl = sin(uv.x * uResolution.x * (uSubcarrierFreq * 0.55) + lineY * 1.57 + uTime * 28.0);
    Y += crawl * edgeStrength * 0.014;

    // 4. Separate luma grain & low-frequency blotchy chroma noise (heavier in dark shadows)
    float shadowWeight = 1.0 - smoothstep(0.05, 0.72, Y);
    float lumaGrain = (hash21(vec2(uv.x * uResolution.x * 0.9, lineY + uTime * 113.0)) - 0.5) * 2.0;
    Y += lumaGrain * uLumaNoise * (0.65 + 0.55 * shadowWeight);

    // Coarse horizontal chroma streaks / color blotches characteristic of oxide tape
    vec2 cNoiseCoord = vec2(uv.x * 26.0 + uTime * 1.7, lineY * 0.42 + floor(uTime * 25.0) * 1.3);
    float cNoiseI = (noise2(cNoiseCoord) - 0.5) * 2.0;
    float cNoiseQ = (noise2(cNoiseCoord + vec2(17.3, 9.1)) - 0.5) * 2.0;
    IQ += vec2(cNoiseI, cNoiseQ) * uChromaNoise * (0.45 + 0.85 * shadowWeight);

    // Tracking static & monochrome snow overlay (on tracking bands / head switch / REC burst)
    if (totalTrackingNoise > 0.01) {
        float snow = hash21(vec2(uv.x * uResolution.x * 1.25, lineY * 1.3 + uTime * 173.0));
        float streak = smoothstep(0.72, 0.98, noise2(vec2(uv.x * 18.0 + uTime * 9.0, lineY * 0.8)));
        float nAmt = totalTrackingNoise * (0.28 + 0.55 * streak);
        Y = mix(Y, 0.25 + snow * 0.75, nAmt);
        IQ *= (1.0 - nAmt * 0.85);
    }

    if (hsMask > 0.01) {
        float hsSnow = hash21(vec2(uv.x * uResolution.x + uTime * 211.0, lineY));
        float hsStreak = smoothstep(0.62, 0.94, hash21(vec2(floor(uv.x * 24.0), lineY + floor(uTime * 50.0))));
        Y = mix(Y, hsSnow * 0.92 + 0.08, hsMask * (0.42 + 0.45 * hsStreak));
        IQ *= (1.0 - hsMask * 0.65);
    }

    // 5. Random oxide dropouts (short white/grey horizontal streaks)
    float dropoutFrame = floor(uTime * 24.0);
    float lineSeed = hash21(vec2(lineY, dropoutFrame * 1.37));
    if (lineSeed > (1.0 - uDropoutRate * 0.018 - burst * 0.06)) {
        float startX = hash21(vec2(lineY + 7.1, dropoutFrame * 2.13));
        float lenX = 0.04 + hash21(vec2(lineY + 13.7, dropoutFrame)) * 0.16;
        if (uv.x > startX && uv.x < startX + lenX) {
            float fade = 1.0 - (uv.x - startX) / lenX;
            Y = mix(Y, 0.86 + 0.12 * hash11(uv.x * 100.0), fade * 0.82);
            IQ *= 0.25;
        }
    }

    // 6. Convert back to RGB with slight warm magnetic-tape shadow cast
    vec3 rgb = yiqToRgb(vec3(Y, IQ.x, IQ.y));
    rgb += vec3(0.014, 0.008, -0.004) * shadowWeight;

    // Gentle analog contrast roll-off
    rgb = clamp(rgb, 0.0, 1.0);
    fragColor = vec4(rgb, 1.0);
}
"""

    /**
     * PASS 4: Simple aspect-preserving textured blit for Preview Surface and MediaCodec Surface.
     */
    const val PASS4_BLIT_FRAG = """#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uTexture;

void main() {
    fragColor = texture(uTexture, vTexCoord);
}
"""
}
