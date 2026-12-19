package com.voyagersquare.vhssh1.gl

/**
 * Multi-pass GLSL ES 3.0 shader pipeline calibrated to real 1988–1989 VHS camcorder footage:
 * - Pass 1: Plastic consumer camcorder lens (subtle barrel bow, radial edge softness,
 *           edge-preserving bilateral micro-detail smoothing so tiny specks/dots vanish while
 *           faces & silhouettes remain natural, misty optical halation, CCD vertical smear,
 *           lower-contrast analog curve with milky lifted blacks).
 * - Pass 2: True field-weave interlacing + pixel-matrix OSD burn-in (OSD stays crisp & readable
 *           because micro-detail smoothing happens strictly in Pass 1 before OSD overlay!).
 * - Pass 3: Helical-scan VHS composite YIQ degradation with silky, horizontally-correlated
 *           magnetic tape grain (no sharp 1x1 pixel sand/dots!), 629 kHz colour-under smear,
 *           thin head-switching tear, dropouts, and subtle left-edge blanking tint.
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
     * PASS 1: Plastic Camcorder Lens + Bilateral Micro-Detail Smoothing (OES Camera -> 4:3 SD FBO)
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
uniform float uBlackLift;
uniform float uBloomStrength;
uniform float uSmearStrength;
uniform float uLensSoftness; // Format-scaled plastic-lens & micro-detail smoothing strength

vec2 toCameraUv(vec2 uv) {
    vec2 p = clamp(uv, 0.0, 1.0);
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
    // Subtle plastic-lens barrel distortion (tiny organic bow toward corners)
    vec2 d = vTexCoord - 0.5;
    float r2 = dot(d, d);
    vec2 lensUv = clamp(0.5 + d * (1.0 + r2 * 0.055 * uLensSoftness), 0.0, 1.0);

    // Chromatic aberration typical of cheap 1980s/90s molded plastic lens elements
    vec2 caOffset = d * r2 * (0.017 * uLensSoftness);
    vec3 baseSample = texture(uCameraTex, toCameraUv(lensUv)).rgb;
    float rCh = texture(uCameraTex, toCameraUv(lensUv + caOffset)).r;
    float bCh = texture(uCameraTex, toCameraUv(lensUv - caOffset)).b;
    vec3 center = vec3(rCh, baseSample.g, bCh);

    // Radial optical softness: smooth in center, noticeably softer toward corners
    float radBlur = (1.35 + 2.15 * smoothstep(0.08, 0.72, r2 * 1.45)) * uLensSoftness;
    vec2 stepPx = uTexelSize * radBlur;

    // 9-tap edge-preserving micro-detail smoothing (light bilateral filter):
    // Melts tiny dots, pores, wall grain & smartphone micro-sharpening into smooth analog tones
    // while keeping major shapes, faces & lettering cleanly recognizable (refs 471-548).
    vec3 smoothSum = center * 1.2;
    float wSum = 1.2;
    float centerY = luma(center);
    float rangeSigma = 0.075 + 0.045 * uLensSoftness;

    for (int iy = -1; iy <= 1; iy++) {
        for (int ix = -1; ix <= 1; ix++) {
            if (ix == 0 && iy == 0) continue;
            vec2 off = vec2(float(ix), float(iy)) * stepPx;
            vec3 s = texture(uCameraTex, toCameraUv(lensUv + off)).rgb;
            float dy = luma(s) - centerY;
            float wSpatial = (ix == 0 || iy == 0) ? 0.90 : 0.65;
            float wRange = exp(-(dy * dy) / (2.0 * rangeSigma * rangeSigma));
            float w = wSpatial * wRange;
            smoothSum += s * w;
            wSum += w;
        }
    }
    vec3 bilateral = smoothSum / wSum;

    // Second gentle wide plastic-lens Gaussian ring (softens residual tiny edges smoothly)
    vec2 ringOff = uTexelSize * (1.85 + 1.4 * r2) * uLensSoftness;
    vec3 wideSoft = (
        texture(uCameraTex, toCameraUv(lensUv + vec2( ringOff.x, 0.0))).rgb +
        texture(uCameraTex, toCameraUv(lensUv + vec2(-ringOff.x, 0.0))).rgb +
        texture(uCameraTex, toCameraUv(lensUv + vec2(0.0,  ringOff.y))).rgb +
        texture(uCameraTex, toCameraUv(lensUv + vec2(0.0, -ringOff.y))).rgb
    ) * 0.25;

    // Blend bilateral smooth tones + subtle overall molded-lens diffusion
    float edgeSoftMix = clamp((0.26 + 0.24 * smoothstep(0.10, 0.70, r2 * 1.4)) * uLensSoftness, 0.0, 0.62);
    vec3 col = mix(bilateral, wideSoft, edgeSoftMix);

    // Classic CCD vertical smear on bright lights/reflections
    vec3 smearColor = vec3(0.0);
    for (int i = -6; i <= 6; i++) {
        if (i == 0) continue;
        float wy = float(i) * 0.064;
        vec2 suv = clamp(vec2(lensUv.x, lensUv.y + wy), 0.0, 1.0);
        vec3 sc = texture(uCameraTex, toCameraUv(suv)).rgb;
        float excess = max(luma(sc) - 0.88, 0.0);
        float w = 1.0 - abs(float(i)) / 7.5;
        smearColor += sc * excess * w;
    }
    col += smearColor * uSmearStrength;

    // Soft misty plastic-lens veiling glare / bloom around bright areas (refs 471, 479, 548)
    vec3 b1 = (
        texture(uCameraTex, toCameraUv(lensUv + vec2( 3.2,  0.0) * uTexelSize)).rgb +
        texture(uCameraTex, toCameraUv(lensUv + vec2(-3.2,  0.0) * uTexelSize)).rgb +
        texture(uCameraTex, toCameraUv(lensUv + vec2( 0.0,  3.0) * uTexelSize)).rgb +
        texture(uCameraTex, toCameraUv(lensUv + vec2( 0.0, -3.0) * uTexelSize)).rgb
    ) * 0.25;
    vec3 b2 = (
        texture(uCameraTex, toCameraUv(lensUv + vec2( 7.0,  5.0) * uTexelSize)).rgb +
        texture(uCameraTex, toCameraUv(lensUv + vec2(-7.0,  5.0) * uTexelSize)).rgb +
        texture(uCameraTex, toCameraUv(lensUv + vec2( 7.0, -5.0) * uTexelSize)).rgb +
        texture(uCameraTex, toCameraUv(lensUv + vec2(-7.0, -5.0) * uTexelSize)).rgb
    ) * 0.25;
    vec3 bloom = max(b1 - vec3(0.64), vec3(0.0)) * 0.62 + max(b2 - vec3(0.70), vec3(0.0)) * 0.48;
    col += bloom * vec3(1.08, 0.99, 0.90) * uBloomStrength;

    // Softer vintage analog contrast (reduced punch + milky floor + gentle highlight ceiling)
    col = clamp((col - 0.5) * 0.96 + 0.51, 0.0, 1.0);
    vec3 blackCol = vec3(uBlackLift, uBlackLift * 0.97, uBlackLift * 1.03);
    col = mix(blackCol, vec3(0.975, 0.965, 0.950), pow(col, vec3(0.96)));

    // Gentle plastic-lens corner falloff
    float vig = 1.0 - smoothstep(0.28, 0.90, r2 * 1.42);
    col *= mix(0.86, 1.0, vig);

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""

    /**
     * PASS 2: True Interlace field-weave + OSD burn-in.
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

    // Subtle interlaced line softness
    float scanDark = (abs(isOdd - uFieldParity) < 0.5) ? 1.0 : 0.982;
    col *= scanDark;

    if (uOsdEnabled > 0.5) {
        vec4 osd = texture(uOsdTex, vec2(uv.x, 1.0 - uv.y));
        col = mix(col, osd.rgb, osd.a);
    }

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""

    /**
     * PASS 3: Helical-scan VHS composite YIQ degradation with silky, horizontally-correlated
     * magnetic tape noise (eliminating harsh 1x1 pixel digital specks/dots).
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

    // 2. Thin authentic head-switching strip at bottom edge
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

    // 3. YIQ horizontal filtering (~240 TVL luma + silky vertical softness, 629 kHz chroma)
    float lb = uLumaBlurPx;
    float cb = uChromaBlurPx;
    float cShift = (uChromaShiftPx + totalTrackingNoise * 3.0) * texel.x;

    float ySum = 0.0;
    float yW = 0.0;
    for (int i = -4; i <= 4; i++) {
        float fi = float(i);
        float w = exp(-0.20 * fi * fi);
        vec2 suv = vec2(clamp(uv.x + fi * lb * 0.44 * texel.x, 0.0, 1.0), uv.y);
        float yy = rgbToYiq(texture(uSignalTex, suv).rgb).x;
        float yyV = 0.5 * (
            rgbToYiq(texture(uSignalTex, vec2(suv.x, clamp(uv.y + texel.y, 0.0, 1.0))).rgb).x +
            rgbToYiq(texture(uSignalTex, vec2(suv.x, clamp(uv.y - texel.y, 0.0, 1.0))).rgb).x
        );
        ySum += mix(yy, yyV, uVerticalSoftness) * w;
        yW += w;
    }
    float Y = ySum / yW;

    // Gentle analog edge enhancement / overshoot (kept subtle so image stays smooth)
    float ringOffset = (2.8 + lb * 0.55) * texel.x;
    float ringLeft  = rgbToYiq(texture(uSignalTex, vec2(clamp(uv.x - ringOffset, 0.0, 1.0), uv.y)).rgb).x;
    float ringRight = rgbToYiq(texture(uSignalTex, vec2(clamp(uv.x + ringOffset, 0.0, 1.0), uv.y)).rgb).x;
    float ringCenter = rgbToYiq(texture(uSignalTex, uv).rgb).x;
    float ringDelta = ringCenter - 0.5 * (ringLeft + ringRight);
    Y += clamp(ringDelta * uRinging, -0.09, 0.09);

    // Wide 11-tap 629 kHz colour-under chroma smear + rightward lag + 1-line vertical average
    vec2 iqSum = vec2(0.0);
    float iqW = 0.0;
    for (int i = -5; i <= 5; i++) {
        float fi = float(i);
        float w = exp(-0.14 * fi * fi);
        vec2 cuv = vec2(clamp(uv.x - cShift + fi * cb * 0.25 * texel.x, 0.0, 1.0), uv.y);
        vec2 iqSample = rgbToYiq(texture(uSignalTex, cuv).rgb).yz;
        vec2 cuvDown = vec2(cuv.x, clamp(uv.y - texel.y, 0.0, 1.0));
        iqSample = mix(iqSample, rgbToYiq(texture(uSignalTex, cuvDown).rgb).yz, 0.40);
        iqSum += iqSample * w;
        iqW += w;
    }
    vec2 IQ = iqSum / iqW;

    float shadowMask = smoothstep(0.08, 0.32, Y);
    float highlightDesat = 1.0 - smoothstep(0.86, 0.99, Y) * 0.45;
    IQ = rotHue(IQ, uChromaHueTint + (noise1(uTime * 0.6 + uv.y * 2.2) - 0.5) * 0.030);
    IQ *= uSaturation * mix(0.45, 1.0, shadowMask) * highlightDesat;

    // Very subtle subcarrier dot crawl on sharp edges only
    float edgeStrength = clamp(abs(ringLeft - ringRight) * 2.6, 0.0, 1.0);
    float crawl = sin(uv.x * uResolution.x * (uSubcarrierFreq * 0.55) + lineY * 1.57 + uTime * 24.0);
    Y += crawl * edgeStrength * 0.005;

    // 4. Silky, horizontally-correlated magnetic tape grain (NO crisp 1x1 pixel sand/dots!)
    float shadowNoiseW = pow(1.0 - smoothstep(0.05, 0.62, Y), 1.45);
    float bandGrain = (noise2(vec2(uv.x * uResolution.x * 0.24 + uTime * 19.0, lineY * 0.55 + floor(uTime * 25.0) * 1.7)) - 0.5) * 2.0;
    float fineSoft = (noise2(vec2(uv.x * uResolution.x * 0.48 + uTime * 41.0, lineY * 0.90 + uTime * 31.0)) - 0.5) * 2.0;
    float lumaGrain = bandGrain * 0.68 + fineSoft * 0.32;
    Y += lumaGrain * uLumaNoise * (0.24 + 1.05 * shadowNoiseW);

    vec2 cNoiseCoord = vec2(uv.x * 16.0 + uTime * 1.2, lineY * 0.34 + floor(uTime * 25.0) * 1.3);
    float cNoiseI = (noise2(cNoiseCoord) - 0.5) * 2.0;
    float cNoiseQ = (noise2(cNoiseCoord + vec2(17.3, 9.1)) - 0.5) * 2.0;
    IQ += vec2(cNoiseI, cNoiseQ) * uChromaNoise * (0.20 + 1.00 * shadowNoiseW);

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

    float leftEdge = smoothstep(0.032, 0.0, uv.x);
    rgb = mix(rgb, rgb * vec3(0.92, 1.06, 0.91) + vec3(0.0, 0.025, 0.0), leftEdge * 0.65);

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
