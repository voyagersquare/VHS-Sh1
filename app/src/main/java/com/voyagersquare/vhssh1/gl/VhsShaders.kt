package com.voyagersquare.vhssh1.gl

/**
 * Multi-pass GLSL ES 3.0 shader pipeline calibrated to real 1988–1995 sunny-day VHS camcorder
 * footage (measured black floor p1 ≈ 0.074, highlight clip p99 ≈ 0.992, creamy daylight grain,
 * ~240 TVL luma bandwidth, 629 kHz colour-under chroma bleed, thin head-switching tear,
 * specular highlight bloom, and subtle left-edge green blanking tint).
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
     * PASS 1: 1980s CCD / Lens optical capture (OES Camera -> 4:3 SD FBO)
     * - Exact orientation + 4:3 aspect-preserving crop
     * - Subtle 1980s zoom-lens softness + radial chromatic aberration
     * - Strong soft specular bloom/halation on bright sunny highlights
     * - CCD vertical highlight smear
     * - Narrower dynamic range (S-curve pushing bright sun/sky to pure 1.000 + milky black lift ~0.072)
     */
    const val PASS1_CCD_CAPTURE_FRAG = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform samplerExternalOES uCameraTex;
uniform mat4 uTexMatrix;
uniform vec2 uCropScale;
uniform vec2 uTexelSize;
uniform float uMirrorX;
uniform float uUvRotRad;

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
    vec2 d = uv - 0.5;
    float r2 = dot(d, d);
    vec2 caOffset = d * r2 * 0.013;

    // Gentle optical softness (older 1980s consumer zoom glass, not clinical phone sharpening)
    vec3 center = texture(uCameraTex, toCameraUv(uv)).rgb;
    float r = texture(uCameraTex, toCameraUv(uv + caOffset)).r;
    float b = texture(uCameraTex, toCameraUv(uv - caOffset)).b;
    vec3 sharp = vec3(r, center.g, b);

    vec3 softTap = (
        texture(uCameraTex, toCameraUv(uv + vec2( uTexelSize.x * 1.1, 0.0))).rgb +
        texture(uCameraTex, toCameraUv(uv + vec2(-uTexelSize.x * 1.1, 0.0))).rgb +
        texture(uCameraTex, toCameraUv(uv + vec2(0.0,  uTexelSize.y * 0.9))).rgb +
        texture(uCameraTex, toCameraUv(uv + vec2(0.0, -uTexelSize.y * 0.9))).rgb
    ) * 0.25;
    vec3 col = mix(sharp, softTap, 0.34);

    // Classic CCD vertical smear on very bright lights/reflections
    vec3 smearColor = vec3(0.0);
    for (int i = -6; i <= 6; i++) {
        if (i == 0) continue;
        float wy = float(i) * 0.064;
        vec2 suv = clamp(vec2(uv.x, uv.y + wy), 0.0, 1.0);
        vec3 sc = texture(uCameraTex, toCameraUv(suv)).rgb;
        float excess = max(luma(sc) - 0.88, 0.0);
        float w = 1.0 - abs(float(i)) / 7.5;
        smearColor += sc * excess * w;
    }
    col += smearColor * 0.075;

    // Generous creamy optical bloom/halation around bright sunny highlights (refs 440, 443, 448, 453)
    vec3 b1 = (
        texture(uCameraTex, toCameraUv(uv + vec2( 2.8,  0.0) * uTexelSize)).rgb +
        texture(uCameraTex, toCameraUv(uv + vec2(-2.8,  0.0) * uTexelSize)).rgb +
        texture(uCameraTex, toCameraUv(uv + vec2( 0.0,  2.6) * uTexelSize)).rgb +
        texture(uCameraTex, toCameraUv(uv + vec2( 0.0, -2.6) * uTexelSize)).rgb
    ) * 0.25;
    vec3 b2 = (
        texture(uCameraTex, toCameraUv(uv + vec2( 6.0,  4.0) * uTexelSize)).rgb +
        texture(uCameraTex, toCameraUv(uv + vec2(-6.0,  4.0) * uTexelSize)).rgb +
        texture(uCameraTex, toCameraUv(uv + vec2( 6.0, -4.0) * uTexelSize)).rgb +
        texture(uCameraTex, toCameraUv(uv + vec2(-6.0, -4.0) * uTexelSize)).rgb
    ) * 0.25;
    vec3 bloom = max(b1 - vec3(0.70), vec3(0.0)) * 0.65 + max(b2 - vec3(0.76), vec3(0.0)) * 0.45;
    // Slight warm cream tint matching measured highlight RGB [0.964, 0.939, 0.915]
    col += bloom * vec3(1.10, 0.98, 0.88) * 0.48;

    // 1980s CCD limited dynamic range (~6-7 stops):
    // slightly punchier mid-highlights that clip naturally toward pure 1.000,
    // combined with milky neutral-cool lifted blacks (measured p1 ≈ 0.074).
    col = clamp((col - 0.5) * 1.18 + 0.52, 0.0, 1.0);
    col = mix(vec3(0.068, 0.066, 0.070), vec3(1.0, 0.988, 0.972), pow(col, vec3(0.94)));

    // Very subtle optical corner falloff (vintage zoom lens)
    float vig = 1.0 - smoothstep(0.32, 0.92, r2 * 1.38);
    col *= mix(0.88, 1.0, vig);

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
uniform float uFieldParity;
uniform float uScanlines;
uniform float uOsdEnabled;

void main() {
    vec2 uv = vTexCoord;
    float lineIndex = floor(uv.y * uScanlines);
    float isOdd = mod(lineIndex, 2.0);

    vec3 curr = texture(uCurrentFrame, uv).rgb;
    vec3 prev = texture(uPrevFrame, uv).rgb;
    vec3 col = (abs(isOdd - uFieldParity) < 0.5) ? curr : mix(prev, curr, 0.24);

    // Subtle interlaced line softness (less harsh than artificial CRT scanline bars)
    float scanDark = (abs(isOdd - uFieldParity) < 0.5) ? 1.0 : 0.978;
    col *= scanDark;

    if (uOsdEnabled > 0.5) {
        vec4 osd = texture(uOsdTex, vec2(uv.x, 1.0 - uv.y));
        col = mix(col, osd.rgb, osd.a);
    }

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""

    /**
     * PASS 3: Helical-scan VHS composite YIQ degradation
     * Tuned directly against 1988 sunny-day VHS captures:
     * - ~240 TVL horizontal luma softness + subtle vertical softness
     * - 629 kHz colour-under heavy horizontal chroma smear + rightward lag
     * - Clean daylight noise floor (heavier only in dark shadows & LP/EP)
     * - Thin 4-6 scanline head-switching tear at bottom edge
     * - Subtle left-edge greenish blanking tint (refs 447, 448, 449)
     * - Selective neutral shadows with vivid soft-bleeding primaries
     */
    const val PASS3_VHS_COMPOSITE_FRAG = """#version 300 es
precision highp float;

in vec2 vTexCoord;
out vec4 fragColor;

uniform sampler2D uSignalTex;
uniform vec2 uResolution;
uniform float uTime;
uniform float uLumaBlurPx;
uniform float uVerticalSoftness;
uniform float uChromaBlurPx;
uniform float uChromaShiftPx;
uniform float uRinging;
uniform float uLumaNoise;
uniform float uChromaNoise;
uniform float uLineJitterPx;
uniform float uHeadSwitchLines;
uniform float uDropoutRate;
uniform float uSaturation;
uniform float uTracking;
uniform float uGlitchBurst;
uniform float uSubcarrierFreq;
uniform float uChromaHueTint;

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

    // 1. Subtle TBC-less line jitter
    float jitterBase = (hash21(vec2(lineY * 0.73, floor(uTime * 29.0))) - 0.5) * 2.0;
    float slowWave = sin(uv.y * 17.0 + uTime * 2.8) * 0.45 +
                     sin(uv.y * 43.0 - uTime * 6.2) * 0.25;
    float jitterPx = (jitterBase * 0.45 + slowWave * 0.55) * uLineJitterPx;

    float trackingBandPos = fract(uTime * (uTracking >= 0.0 ? 0.35 : -0.35) + 0.15);
    float distToBand = min(abs(uv.y - trackingBandPos), 1.0 - abs(uv.y - trackingBandPos));
    float bandMask = smoothstep(0.14 + trackAmt * 0.12, 0.0, distToBand) * smoothstep(0.03, 0.25, trackAmt);
    float bandMask2 = smoothstep(0.09, 0.0, abs(uv.y - fract(trackingBandPos + 0.52))) * smoothstep(0.32, 0.85, trackAmt);
    float totalTrackingNoise = clamp(bandMask + bandMask2 * 0.85 + burst * 0.75, 0.0, 1.0);

    jitterPx += totalTrackingNoise * (sin(uv.y * 95.0 + uTime * 42.0) * 9.0 + jitterBase * 7.0);

    // 2. Thin authentic head-switching strip at bottom edge (matches refs 440-453)
    float hsLines = uHeadSwitchLines + 1.2 * sin(uTime * 9.5);
    float hsHeight = hsLines * texel.y;
    float hsMask = 0.0;
    if (uv.y < hsHeight) {
        hsMask = smoothstep(hsHeight, hsHeight * 0.1, uv.y);
        float tear = (1.0 - uv.y / hsHeight);
        float hsShift = (0.008 + 0.018 * tear * tear) + (hash21(vec2(lineY, floor(uTime * 50.0))) - 0.35) * 0.010;
        uv.x += hsShift;
    }

    uv.x += jitterPx * texel.x;
    if (burst > 0.01) {
        uv.y = fract(uv.y + (hash11(floor(uTime * 40.0)) - 0.5) * burst * 0.075);
    }
    uv.x = clamp(uv.x, 0.0, 1.0);
    uv.y = clamp(uv.y, 0.0, 1.0);

    // 3. YIQ horizontal filtering (~240 TVL luma, ~35-45 TVL / 629 kHz chroma)
    float lb = uLumaBlurPx;
    float cb = uChromaBlurPx;
    float cShift = (uChromaShiftPx + totalTrackingNoise * 3.0) * texel.x;

    float ySum = 0.0;
    float yW = 0.0;
    for (int i = -4; i <= 4; i++) {
        float fi = float(i);
        float w = exp(-0.22 * fi * fi);
        vec2 suv = vec2(clamp(uv.x + fi * lb * 0.42 * texel.x, 0.0, 1.0), uv.y);
        float yy = rgbToYiq(texture(uSignalTex, suv).rgb).x;
        // Subtle vertical softness (interlaced VHS playback + lens)
        float yyV = 0.5 * (
            rgbToYiq(texture(uSignalTex, vec2(suv.x, clamp(uv.y + texel.y, 0.0, 1.0))).rgb).x +
            rgbToYiq(texture(uSignalTex, vec2(suv.x, clamp(uv.y - texel.y, 0.0, 1.0))).rgb).x
        );
        ySum += mix(yy, yyV, uVerticalSoftness) * w;
        yW += w;
    }
    float Y = ySum / yW;

    // Subtle analog edge enhancement / overshoot (visible around dark eyeglass frames in ref 445)
    float ringOffset = (2.6 + lb * 0.55) * texel.x;
    float ringLeft  = rgbToYiq(texture(uSignalTex, vec2(clamp(uv.x - ringOffset, 0.0, 1.0), uv.y)).rgb).x;
    float ringRight = rgbToYiq(texture(uSignalTex, vec2(clamp(uv.x + ringOffset, 0.0, 1.0), uv.y)).rgb).x;
    float ringCenter = rgbToYiq(texture(uSignalTex, uv).rgb).x;
    float ringDelta = ringCenter - 0.5 * (ringLeft + ringRight);
    Y += clamp(ringDelta * uRinging, -0.11, 0.11);

    // Wide 11-tap 629 kHz colour-under chroma smear + slight rightward lag + 1-line vertical average
    vec2 iqSum = vec2(0.0);
    float iqW = 0.0;
    for (int i = -5; i <= 5; i++) {
        float fi = float(i);
        float w = exp(-0.14 * fi * fi);
        vec2 cuv = vec2(clamp(uv.x - cShift + fi * cb * 0.25 * texel.x, 0.0, 1.0), uv.y);
        vec2 iqSample = rgbToYiq(texture(uSignalTex, cuv).rgb).yz;
        vec2 cuvDown = vec2(cuv.x, clamp(uv.y - texel.y, 0.0, 1.0));
        iqSample = mix(iqSample, rgbToYiq(texture(uSignalTex, cuvDown).rgb).yz, 0.36);
        iqSum += iqSample * w;
        iqW += w;
    }
    vec2 IQ = iqSum / iqW;

    // Keep shadows neutral while vivid primaries bleed softly (red hat / blue jacket / yellow van!)
    float shadowMask = smoothstep(0.08, 0.32, Y);
    float highlightDesat = 1.0 - smoothstep(0.86, 0.99, Y) * 0.45;
    IQ = rotHue(IQ, uChromaHueTint + (noise1(uTime * 0.6 + uv.y * 2.2) - 0.5) * 0.032);
    IQ *= uSaturation * mix(0.45, 1.0, shadowMask) * highlightDesat;

    // Subtle subcarrier dot crawl on sharp vertical transitions
    float edgeStrength = clamp(abs(ringLeft - ringRight) * 3.0, 0.0, 1.0);
    float crawl = sin(uv.x * uResolution.x * (uSubcarrierFreq * 0.55) + lineY * 1.57 + uTime * 24.0);
    Y += crawl * edgeStrength * 0.008;

    // 4. Clean daylight noise (concentrated mostly in darker shadows, never overpowering sunny scenes)
    float shadowNoiseW = pow(1.0 - smoothstep(0.05, 0.62, Y), 1.45);
    float lumaGrain = (hash21(vec2(uv.x * uResolution.x * 0.85, lineY + uTime * 113.0)) - 0.5) * 2.0;
    Y += lumaGrain * uLumaNoise * (0.28 + 1.15 * shadowNoiseW);

    vec2 cNoiseCoord = vec2(uv.x * 22.0 + uTime * 1.4, lineY * 0.40 + floor(uTime * 25.0) * 1.3);
    float cNoiseI = (noise2(cNoiseCoord) - 0.5) * 2.0;
    float cNoiseQ = (noise2(cNoiseCoord + vec2(17.3, 9.1)) - 0.5) * 2.0;
    IQ += vec2(cNoiseI, cNoiseQ) * uChromaNoise * (0.22 + 1.10 * shadowNoiseW);

    // Tracking static & snow (only when tracking is off or on REC/STOP burst)
    if (totalTrackingNoise > 0.01) {
        float snow = hash21(vec2(uv.x * uResolution.x * 1.25, lineY * 1.3 + uTime * 173.0));
        float streak = smoothstep(0.72, 0.98, noise2(vec2(uv.x * 18.0 + uTime * 9.0, lineY * 0.8)));
        float nAmt = totalTrackingNoise * (0.25 + 0.55 * streak);
        Y = mix(Y, 0.25 + snow * 0.75, nAmt);
        IQ *= (1.0 - nAmt * 0.85);
    }

    if (hsMask > 0.01) {
        float hsSnow = hash21(vec2(uv.x * uResolution.x + uTime * 211.0, lineY));
        float hsStreak = smoothstep(0.62, 0.94, hash21(vec2(floor(uv.x * 24.0), lineY + floor(uTime * 50.0))));
        Y = mix(Y, hsSnow * 0.88 + 0.12, hsMask * (0.35 + 0.42 * hsStreak));
        IQ *= (1.0 - hsMask * 0.60);
    }

    // 5. Occasional oxide dropouts
    float dropoutFrame = floor(uTime * 24.0);
    float lineSeed = hash21(vec2(lineY, dropoutFrame * 1.37));
    if (lineSeed > (1.0 - uDropoutRate * 0.015 - burst * 0.06)) {
        float startX = hash21(vec2(lineY + 7.1, dropoutFrame * 2.13));
        float lenX = 0.03 + hash21(vec2(lineY + 13.7, dropoutFrame)) * 0.12;
        if (uv.x > startX && uv.x < startX + lenX) {
            float fade = 1.0 - (uv.x - startX) / lenX;
            Y = mix(Y, 0.88 + 0.10 * hash11(uv.x * 100.0), fade * 0.78);
            IQ *= 0.25;
        }
    }

    vec3 rgb = yiqToRgb(vec3(Y, IQ.x, IQ.y));

    // Subtle analog left-edge blanking green tint measured in real VHS transfers (refs 447, 448, 449)
    float leftEdge = smoothstep(0.032, 0.0, uv.x);
    rgb = mix(rgb, rgb * vec3(0.92, 1.06, 0.91) + vec3(0.0, 0.025, 0.0), leftEdge * 0.65);

    // Slight warm highlight / neutral shadow balance matching measured RGB tints
    float hiW = smoothstep(0.72, 0.98, Y);
    rgb += vec3(0.012, 0.004, -0.010) * hiW;

    fragColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);
}
"""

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
