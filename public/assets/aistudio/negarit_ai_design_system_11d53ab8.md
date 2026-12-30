---
name: "Negarit AI Design System"
description: "High-contrast dark-mode Material 3 design system for Negarit Offline Voice Assistant, pairing deep Ethiopian forest green and warm ochre gold with crisp Ge'ez and Latin typography."
---

## Overview

Negarit AI ("ነጋሪት ድምፅ ረዳት" — *The Herald*) is a 100% offline-first, voice-controlled assistive mobile application designed for Ethiopian users. Its visual language combines **Corporate / Modern** Material 3 structure with **High-Contrast / Bold** outdoor legibility: deep charcoal surfaces, rich forest green primary containers, warm gold/ochre accents, and generous touch targets for single-handed operation.

Every screen supports bilingual Amharic (Ge'ez script) and English copy, with Amharic prominently emphasized and paired with clear Material Symbols iconography so critical actions—especially voice confirmation—remain unambiguous.

## Colors

The palette is anchored in a deep charcoal dark theme (`#131313`) to prevent halation while preserving outdoor contrast. Deep Ethiopian forest green (`#0F5132`) serves as the primary container and active voice anchor, while warm ochre gold (`#D4A373` / `#F0BD8B`) highlights secondary badges, offline status, and safety warnings.

- **Primary:** Soft mint-sage (`#95D4AC`) for high-contrast interactive fills on dark surfaces, paired with deep forest green (`#0F5132`) for primary containers.
- **Secondary & Tertiary:** Warm gold (`#F0BD8B`) and amber ochre (`#FFB780`) for bilingual highlights, model readiness, and countdown indicators.
- **Surfaces:** Tonal charcoal steps (`#0E0E0E` → `#131313` → `#1C1B1B` → `#201F1F` → `#2A2A2A` → `#353534`) establish hierarchy without heavy drop shadows.

```yaml
colors:
  brand-green: "#0F5132"
  brand-green-deep: "#1B4332"
  brand-gold: "#D4A373"
  brand-ochre: "#F4A261"
  primary: "#95D4AC"
  on-primary: "#003920"
  primary-container: "#0F5132"
  on-primary-container: "#84C39B"
  secondary: "#F0BD8B"
  on-secondary: "#482904"
  secondary-container: "#65411A"
  on-secondary-container: "#E1AF7E"
  tertiary: "#FFB780"
  on-tertiary: "#4E2600"
  tertiary-container: "#6F3800"
  on-tertiary-container: "#F4A261"
  error: "#FFB4AB"
  on-error: "#690005"
  error-container: "#93000A"
  on-error-container: "#FFDAD6"
  background: "#131313"
  on-background: "#E5E2E1"
  surface: "#131313"
  surface-dim: "#131313"
  surface-bright: "#393939"
  surface-container-lowest: "#0E0E0E"
  surface-container-low: "#1C1B1B"
  surface-container: "#201F1F"
  surface-container-high: "#2A2A2A"
  surface-container-highest: "#353534"
  on-surface: "#E5E2E1"
  surface-variant: "#404942"
  on-surface-variant: "#C0C9C0"
  outline: "#8A938B"
  outline-variant: "#404942"
  inverse-surface: "#E5E2E1"
  inverse-on-surface: "#313030"
  inverse-primary: "#2D6A48"
  shadow: "#000000"
  scrim: "#000000"
```

## Typography

**Red Hat Text** anchors geometric headings and Amharic/English bilingual titles, **Radio Canada Big** provides open-counter neo-grotesque clarity for body copy and transcripts, and **Source Code Pro** formats SHA-256 checksums, storage metrics, and NDK diagnostics. Screens also load `Noto Sans Ethiopic` so Ge'ez script renders with balanced stroke weight alongside Latin characters.

```yaml
typography:
  display-lg:
    fontFamily: "Red Hat Text"
    fontSize: 40px
    fontWeight: 700
    lineHeight: 46px
    letterSpacing: -0.5px
  display-lg-mobile:
    fontFamily: "Red Hat Text"
    fontSize: 28px
    fontWeight: 700
    lineHeight: 34px
    letterSpacing: -0.25px
  headline-lg:
    fontFamily: "Red Hat Text"
    fontSize: 32px
    fontWeight: 700
    lineHeight: 38px
    letterSpacing: -0.25px
  headline-lg-mobile:
    fontFamily: "Red Hat Text"
    fontSize: 22px
    fontWeight: 700
    lineHeight: 28px
    letterSpacing: 0px
  headline-sm:
    fontFamily: "Red Hat Text"
    fontSize: 20px
    fontWeight: 600
    lineHeight: 26px
    letterSpacing: 0px
  title-md:
    fontFamily: "Red Hat Text"
    fontSize: 16px
    fontWeight: 600
    lineHeight: 22px
    letterSpacing: 0.1px
  body-lg:
    fontFamily: "Radio Canada Big"
    fontSize: 16px
    fontWeight: 400
    lineHeight: 24px
    letterSpacing: 0.15px
  body-md:
    fontFamily: "Radio Canada Big"
    fontSize: 14px
    fontWeight: 400
    lineHeight: 20px
    letterSpacing: 0.15px
  body-sm:
    fontFamily: "Radio Canada Big"
    fontSize: 12px
    fontWeight: 400
    lineHeight: 16px
    letterSpacing: 0.2px
  label-lg:
    fontFamily: "Red Hat Text"
    fontSize: 14px
    fontWeight: 600
    lineHeight: 20px
    letterSpacing: 0.1px
  label-sm:
    fontFamily: "Red Hat Text"
    fontSize: 12px
    fontWeight: 600
    lineHeight: 16px
    letterSpacing: 0.4px
  mono-sm:
    fontFamily: "Source Code Pro"
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0px
```

## Layout & Spacing

Mobile-first **Fluid Grid** targeting `390px` viewports with `16px` horizontal page margins and a strict `4px` / `8px` spacing rhythm. Interactive touch targets (voice mic button, confirmation actions, quick shortcuts, bottom navigation items) maintain a minimum `48px` height for reliable outdoor and assistive use.

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  gutter-md: 12px
  gutter-lg: 16px
  gutter-xl: 24px
  section: 32px
  page-margin: 16px
```

## Elevation & Depth

Hierarchy relies on **Tonal layers** (`surface` → `surface-container-low` → `surface-container` → `surface-container-high`) paired with subtle `1px` `outline-variant` borders on interactive cards and confirmation sheets. Avoid heavy drop shadows or glassmorphic blurs so text remains crisp in bright sunlight.

## Shapes

Generous Material 3 rounded corners soften utility without sacrificing density: `12px` for inputs and compact chips, `16px` for action cards and permission rows, `24px` for modal confirmation sheets, and `9999px` (pill) for the central voice orb, status badges, and primary CTAs.

```yaml
rounded:
  sm: 8px
  DEFAULT: 12px
  md: 16px
  lg: 20px
  xl: 24px
  full: 9999px
```

## Motion & Micro-interaction

Motion is tactile and immediate. Voice activation pulses smoothly at `1200ms`, button state transitions land in `100ms`, and confirmation overlays enter with a `220ms` decelerating curve so high-impact actions feel deliberate.

```yaml
motion:
  state-change:
    duration: 100ms
    delay: 0ms
    timingFunction: ease-out
  surface-enter:
    duration: 220ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
  surface-exit:
    duration: 150ms
    delay: 0ms
    timingFunction: cubic-bezier(0.3, 0, 1, 1)
```

## Voice & Content Strategy

- **Tone of voice:** Direct, reassuring, and privacy-first. Never claim cloud connectivity; emphasize local execution ("100% ኔትወርክ ሳይኖር የሚሰራ | Works 100% Offline").
- **Bilingual pairing:** Display Amharic (Ge'ez script) first or prominently, paired with concise English labels separated by `|` or stacked beneath.
- **Safety copy:** High-impact actions (calling, SMS, banking apps) always state the exact target and contact before execution with explicit "አረጋግጥ / Confirm" and "ሰርዝ / Cancel" verbs.

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Badge** → `@components/badge.html` — `badge-numeric`, `badge-dot`
- **Button** → `@components/button.html` — `button-primary`, `button-icon`, `button-with-icon`
- **Card** → `@components/card.html` — `card-elevated`, `card-action`, `card-interactive`, `card-interactive-2`
- **Toggle** → `@components/toggle.html` — `toggle-standard`, `toggle-label`, `toggle-description`
