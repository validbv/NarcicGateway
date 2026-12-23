# DESIGN.md — Narcic Gateway UI, Motion & Customization Rules

> Source of truth for native Compose UI design decisions, motion budgeting, and customization behavior across `shared/` and `app/`. Read this before modifying or creating any UI surface.

## Color & Surfaces

- **Always use `NaturalPalette` tokens (`NaturalTheme.kt`), never `NeonTheme`, purple glass cards, or ad-hoc neon borders.**
  Why: Natural daylight (`#F2F2F7` canvas, `#FFFFFF` cards, `#16A34A` emerald, `#E7F4F0` upper header wash, `#E5E7EB` hairlines) and midnight dark (`#0B0C0E` or `#000000` AMOLED canvas, `#16181D` cards, `#22C55E` emerald, `#0F1A22` upper header wash, `#272B34` hairlines) adapt cleanly across Light and Dark modes without neon clutter.
  <!-- 2026-12-02: "بخش سرور ها کامل باز طراحی کن ... Make it the ONLY active UI" -->

- **Home hero uses dedicated twin anime window artwork (`anime_window_day.jpg` / `anime_window_night.jpg`) when no custom background is set — never reuse legacy sprite sheets.**
  Why: Fresh seasonal window scenes pair with the connect orb without reusing previous character sprites or heavy multi-frame PNG sheets.
  <!-- 2026-12-02: "تو پنجره طرح از انیمه باشه" / "از قبلی ها نبر" -->

- **Custom gallery backgrounds must apply a multi-stop protective dark scrim (`CustomHeroPhoto`) and immediately stop/uncompose the default anime window & ambient loops.**
  Why: User gallery photos may be bright white or high-contrast; uncomposing `TwinAnimeWindows` frees bitmap memory and stops ambient animators while the dark vertical scrim keeps the connect orb, `+` lines, and text legible.
  <!-- 2026-12-02: Step 4 requirement: "completely stop and release the underlying animated/WebM background ... apply a subtle dark scrim/gradient overlay" -->

- **Code check candidate (`rg` / lint):** Zero references to `NeonTheme`, `NeonWaveAccent`, `NeonAmbientBackground`, `MorphingBlob`, `GirlHero`, `MontaaHero`, `girl_face_sheet`, `montaa_sheet`, `circle_waves_sheet`, or `BentoHomeTiles` under `shared/` or `app/`.

## Spacing & Layout

- **Keep the Connect hero full-bleed (`0dp` padding, `0dp` radius) flush below the `1dp` top header divider, with the circular Connect orb straddling the exact bottom seam.**
  Why: Removing the rounded card chrome around the hero artwork lets the daytime/nighttime window scene (or user gallery photo) span edge-to-edge under `"نارسیس"` while anchoring the orb half over the art and half over the clean canvas.
  <!-- 2026-12-03: Full-bleed edge-to-edge hero & straddling Connect orb -->

- **Render the glowing green+white `+` lines on the unclipped hero container behind `ConnectButtonOrb` — vertical beam from `0dp` top edge down to orb center, horizontal beam full-width (`0..screenWidth`) across the hero bottom edge.**
  Why: Placing `ConnectionPlusBeamsOverlay` inside the unclipped hero container instead of the orb's bounds prevents stubby clipping and keeps the vertical mullion (`0dp..orbCenter`) + edge-to-edge horizon uninterrupted without extending below the orb.
  <!-- 2026-12-03: Unclipped full-width horizontal & top-to-orb vertical glow lines -->

- **Use clean flat bottom tab navigation (`NrgNavBar`) across Connect, Servers, and Settings with direct `dest == current` selection.**
  Why: Eliminates the bulky dark floating capsule and prevents RTL translation offset bugs where the Settings tab stayed highlighted while viewing Connect.
  <!-- 2026-12-03: Unified minimal flat bottom navigation bar & active-tab fix -->

- **Settings root (`NaturalSettingsRoot.kt`) always uses deep search, category filter pills, and grouped inset sections with live value badges — never masonry tiles and never a top 3-card shortcut strip.**
  Why: Users want fast direct scan and full discoverability across all 20+ VPN/anti-censorship/system modules without wasting vertical viewport on duplicate shortcut cards.
  <!-- 2026-12-02: "بخش تنظیمات ... تو هر بخش دیدن تمام تنظیمات" / "فقط اون بخش میانبر بردارن" -->

- **Support 320dp compact viewports, long unbroken server names, and RTL Persian/Arabic natively.**
  Why: Wrap single-line server titles in `Modifier.weight(1f, fill = false)` with `TextOverflow.Ellipsis`, mirror asymmetric directional icons (`ic_chevron_right` via `scaleX = -1f` in RTL), and wrap monospace metrics (`formatElapsed`, `formatRate`, `formatBytes`, ping, IPv4) in `ltrIsolate(...)`.
  <!-- 2026-12-02: Step 5 `/break-ui` verification -->

## Motion & Interaction

- **Route every animation, gesture, stagger, and loop through `LocalMotionPolicy` (`MotionBudget.kt`) with 3 explicit tiers (`AnimationMode`):**
  1. **Normal** (default unless system `ANIMATOR_DURATION_SCALE == 0f`): Damped spring physics (`DampingRatioNoBouncy`), `1:1` hero drag parallax + leading-edge settings swipe-back, full transitions, and calm ambient window wisps (`motion.allowLoops`).
  2. **Medium (Balanced)**: Fast functional `EaseOutExpo` (`CubicBezierEasing(0.23f, 1f, 0.32f, 1f)`) transitions `<= 150ms` only; infinite loops, staggers, and interactive hero drag parallax are uncomposed/disabled; state changes settle once cleanly.
  3. **Off (Battery Saver)**: `0ms` (`snap()`) state changes everywhere; zero infinite transitions or decoders composed; auto-selected on initial load when Android `Settings.Global.ANIMATOR_DURATION_SCALE == 0f` and no explicit user override is saved.
  Why: Ensures instant app-wide battery savings and accessibility compliance without restart whenever toggled in Settings (`UiPage`) or when system power-saver/background policy activates.
  <!-- 2026-12-02: Step 3 requirement -->

- **Animate transforms (`translationX`, `translationY`, `scaleX`, `scaleY`, `alpha`) on GPU `graphicsLayer` instead of per-frame layout `Modifier.offset` or size changes.**
  Why: Prevents repeated measure/layout passes at 60/120Hz in `NrgNavBar` pill glides, `TwinAnimeWindows` drag parallax, and `SettingsScreen` edge swipe-back.

- **Scope edge swipe-back gestures (`SettingsScreen.kt`) to the leading `56.dp` edge strip (`left` in LTR, `right` in RTL).**
  Why: Mirrors the screen's entry edge cleanly in both LTR and RTL while preventing horizontal gesture conflicts with sliders or horizontally scrolling controls inside detail pages.

- **Code check candidate (`rg` / lint):** No `rememberInfiniteTransition`, `infiniteRepeatable`, or `tween(...)` calls in Android UI screens outside a `LocalMotionPolicy` check/spec.

## Customization & Media Rules

- **Pick custom connection backgrounds via Android Photo Picker (`ActivityResultContracts.PickVisualMedia(ImageOnly)`), never requesting `READ_EXTERNAL_STORAGE` or `READ_MEDIA_IMAGES`.**
  Why: Modern scoped Photo Picker protects user privacy and works seamlessly across Android versions without storage permissions.

- **Copy, EXIF-orient, bounds-downsample (`<= 1440px`), and save selected gallery photos into app-private `context.filesDir/backgrounds/` (`AndroidPlatform.kt`), deleting stale copies and offering one-tap "Reset to Default Animated Background".**
  Why: Scoped `PickVisualMedia` URI grants are temporary; internal storage guarantees persistence across restarts while bounded JPEG encoding avoids OOM on high-megapixel camera photos.

- **Bind `showConnectionLines: Boolean` reactively through `AppSettings` and `LocalMotionPolicy`.**
  Why: Toggling Connection Button Lines mid-session in Settings updates `HomeScreen`'s `ConnectionPlusBeamsOverlay` immediately without app restart or interrupting an active VPN tunnel.
