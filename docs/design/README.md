# Knit — Design System Package

Everything you need to build the Knit app in its brand identity. Drop these
files into your codebase, hand them to a designer, or use them as the
single source of truth for the visual system.

---

## What's in this package

```
knit_design_system/
├── README.md                          ← you are here
├── 01_brand_guidelines.md             ← brand essence, voice, logo rules
├── 02_design_tokens.json              ← machine-readable design tokens
├── 03_android_colors.xml              ← Android colors.xml (light)
├── 04_android_colors_night.xml        ← Android colors.xml (dark mode)
├── 05_compose_theme.kt                ← Jetpack Compose theme file
├── 06_web_css_tokens.css              ← CSS variables for web/marketing site
├── 07_screen_patterns.md              ← every screen, spec'd
├── 08_component_library.md            ← every component, spec'd
└── assets/
    ├── knit_logo_horizontal.svg       ← logo + wordmark side by side
    ├── knit_logo_stacked.svg          ← logo above wordmark
    ├── knit_logo_mark.svg             ← stitch lattice only
    ├── knit_logo_wordmark.svg         ← text only
    ├── knit_app_icon_1024.svg         ← App Store / Play Store icon
    └── knit_favicon.svg               ← 32px favicon
```

---

## How to use this

### If you're an Android engineer
1. Copy `03_android_colors.xml` to `app/src/main/res/values/colors.xml`
2. Copy `04_android_colors_night.xml` to `app/src/main/res/values-night/colors.xml`
3. Copy `05_compose_theme.kt` to your theme package
4. Download Fraunces, Inter, and JetBrains Mono from Google Fonts, add to
   `res/font/`
5. Wrap your app in `KnitTheme { ... }`
6. Use `KnitTheme.colors.plum900`, `KnitTheme.typography.h1`, etc.

### If you're a web developer
1. Drop `06_web_css_tokens.css` into your global stylesheet
2. Use CSS variables: `color: var(--plum-900)`, `padding: var(--space-4)`
3. Use the included `.knit-button`, `.knit-input`, `.knit-card` classes
   as a starting point

### If you're a designer (Figma, Sketch, etc.)
1. Read `01_brand_guidelines.md` first to understand the brand
2. Use `02_design_tokens.json` to create local design variables
3. Reference `07_screen_patterns.md` for screen layouts
4. Reference `08_component_library.md` for component anatomy

### If you're handing off to a contractor
Send them all 9 files plus the assets folder. The brand guidelines and
screen patterns docs are written to be read top-to-bottom by someone
who has no prior context on the project.

---

## Quick reference

### Brand
- **Name:** Knit
- **Tagline:** Local AI. Woven in.
- **Personality:** Warm, confident, deliberate, private

### Core palette
- **Primary:** Plum 900 (#4A1942)
- **Accent:** Peach 700 (#D97757)
- **Background:** Cream (#FAF6F4) — never pure white
- **Text:** Ink (#1F1A1D) — never pure black

### Typography
- **Display:** Fraunces (serif, only at 24px+)
- **UI:** Inter (everywhere else)
- **Code:** JetBrains Mono (tool calls, prompts)

### Key principles
1. Cream backgrounds, never pure white
2. Plum primary, Peach accent only (5-10% of any screen)
3. Sentence case always
4. Two font weights only: 400 regular, 500 medium
5. 4px spacing grid
6. 0.5-1px borders, 2px only for focus rings
7. Show tool calls — don't hide them
8. Privacy receipt visible on every screen that touches data

---

## File sizes

This package is intentionally lightweight. All files combined are under
200KB. You can paste any of them into a chat or commit them all to a
fresh design-system repository.

---

## Next steps after this package

You have the brand identity and visual system locked. To actually ship
the app, the next things you need are:

1. **Build the Figma file.** Convert this spec into a Figma design system
   with components, variants, and 10-15 key screens. Estimate: 1 designer,
   1-2 weeks.

2. **Spin up the Android Compose theme.** Drop in the files, swap in the
   real fonts, and build 3-4 screens to validate the system feels right
   on a real device. Estimate: 1 engineer, 1 week.

3. **Create the marketing site.** Use the same tokens. Single page,
   privacy-forward copy, App Store link. Estimate: 1 engineer, 1 week.

4. **Apply for trademark.** Search USPTO TESS (US) and IP India for "Knit"
   in software classes (9 and 42). File ITU applications in the markets
   you'll launch in.

5. **Secure domains.** knit.app and knit.ai if available; getknit.com or
   useknit.com as fallback.

6. **Build the App Store listings.** App name "Knit", subtitle "Local AI.
   Woven in.", description focused on privacy and on-device.

---

## Version

Version 1.0 — initial design system spec.

Last updated: this is the only version. Changes should be tracked in
the design-system repository going forward, not in this static package.
