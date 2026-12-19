# VHS-Sh1

Autentična **VHS kamera / video snimač** za **Android 17 (API 37)**, prilagođena za **Xiaomi 17T Pro** (Leica 0.6× / 1× / 5× + prednja kamera, OpenGL ES 3.2, Dimensity 9500).

## Što aplikacija simulira

### Višefazni GPU video pipeline (`OpenGL ES 3.0+`)
Sve se obrađuje u realnom vremenu i **istovremeno** prikazuje u tražilu i snima u `.mp4` (`MediaCodec` + `MediaMuxer` → `Movies/VHS`):

1. **Pass 1 — CCD senzor & optika (`4:3`)**
   - Pravi **4:3** izrez iz Camera2 toka (gašenje agresivnog `EDGE_MODE` izoštravanja, minimalni NR i gašenje EIS-a gdje HAL dopušta).
   - **CCD vertical smear** kod jakih izvora svjetla (ulične lampe, sunce).
   - Blagi optical bloom/halacija, kromatska aberacija na rubovima, vinjeta, podignuta crna razina i mekši highlighti.
2. **Pass 2 — Pravi interlacing i OSD spržen u signal**
   - **Field weave interlacing**: parne i neparne linije iz trenutnog i prethodnog kadra (`PAL 50i` ili `NTSC 60i`).
   - **Pixel-matrix camcorder OSD** (`5×7` bitmap font) koji se miješa u sliku **prije** YIQ degradacije — pa i tekst autentično krvari bojom i ima analogni halo.
   - **Nezavisni prekidači `OSD` i `DATUM`** — možeš snimati s punim OSD-om i datumom, samo s datumom, samo s OSD-om bez datuma, ili potpuno čistu VHS sliku.
3. **Pass 3 — Kompozitni YIQ VHS signal**
   - Pretvorba `RGB ↔ YIQ`.
   - Ograničena horizontalna oštrina luminancije (`Y`) uz **halo/ringing** na rubovima.
   - Jako horizontalno zamućenje i pomak boje udesno (**chroma bleed / delay**) + 1-line vertikalno miješanje boje.
   - **Time-base jitter** po pojedinoj liniji.
   - **Head-switching noise** na donjih 8–12 linija slike.
   - **Oxide dropouts** (kratke bijelo-sive vodoravne crtice).
   - Odvojeni **luma grain** i krupniji **chroma šum** u sjenama.
   - **Tracking** smetnje (kotačić) i kratki glitch trzaj kod `REC` / `STOP`.

### Autentični VHS audio DSP (`VhsAudioDsp.kt`)
- `AudioRecord` (48 kHz) → obrada u realnom vremenu → `MediaCodec (AAC-LC)`:
  - **Band-pass filter** prilagođen brzini vrpce (`SP` Hi-Fi / `LP` / `EP` mono).
  - **Blaga saturacija** magnetne vrpce (`tanh`).
  - **AGC "pumpanje"** (podiže šum u tišini).
  - **Wow & flutter** mikro-modulacija visine tona.
  - Filtrirani **tape hiss**, tracking pucketanje i mehanički klik gumba `REC`.

## Kontrole
- **PAL / NTSC** prekidač (zadano: **PAL 50i** — `768×576` interni FBO, `960×720` 4:3 `.mp4` izlaz).
- **SP / LP / EP (SLP)** modovi brzine vrpce (stvarno mijenjaju oštrinu, šum, dropoute, bitrate i audio DSP).
- **0.6× / 1× / 5× / SELFI** leće (Xiaomi 17T Pro trostruka kamera).
- **OSD** prekidač (`REC`/`STBY`, `SP`/`LP`/`EP`, brojač, baterija).
- **DATUM** prekidač (nezavisno isključuje/uključuje datum i sat sa snimke).
- **GODINA / POST.** izbornik (trenutna godina ili retro `1988.–2006.`, zadano `1996.`).
- **TRK (Tracking)** klizač (`-1.0` do `+1.0`, `0.0` = čisto).
- Dodir na tražilo za ručni fokus (`AF`/`AE` trigger).

## Build
Zahtijeva **JDK 17+** i **Android SDK 37 (`platforms;android-37.0`, `build-tools;37.0.0`)**:

```bash
./gradlew testDebugUnitTest assembleDebug
```

Debug APK se generira u:
`app/build/outputs/apk/debug/app-debug.apk`