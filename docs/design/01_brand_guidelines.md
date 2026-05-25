# Knit — Brand Guidelines

**Tagline:** Local AI. Woven in.

---

## Brand essence

Knit is the private AI platform that lives on your phone. The name and brand
identity rest on a single metaphor: **separate threads woven into something
whole and useful**. Your agents, your data, your tools — knit together,
locally, into a personal AI fabric.

The brand voice and visual system must always feel:
- **Warm, not cold.** Textile, hearth, hand-made — never metallic or sterile.
- **Confident, not loud.** Quietly capable. The product whispers, doesn't shout.
- **Deliberate, not trendy.** Designed to look right in 5 years, not just today.
- **Private by default.** The privacy story is the product. Every visual
  decision should reinforce it.

---

## Logo system

### Primary mark
A 3×4 grid of knit stitches (V-shapes) in Plum 900, with a single stitch in
column 2, row 3, rendered in Peach 700. The off-center accent stitch signals
"the active agent in the lattice."

### Wordmark
"Knit" in Inter, weight 600, letter-spacing -3px (tightly kerned). Capital K,
lowercase nit. Always in Plum 900 on light backgrounds, Plum 200 on dark.

### Tagline lockup
"LOCAL AI. WOVEN IN." in uppercase, letter-spacing 2.5px, weight 500, color
Smoke (#5C5358). Placed below the wordmark, separated by 16-20px.

### Clear space
Minimum clear space around the logo equals the height of one stitch (about
1/4 the height of the wordmark). Never crowd the mark.

### Minimum sizes
- Wordmark only: 80px wide minimum (screens), 20mm minimum (print)
- Lattice + wordmark: 120px wide minimum
- App icon (lattice only): no minimum, scales down to 16px favicon

### What never to do
- Don't stretch, skew, or distort the lattice
- Don't change colors outside the approved palette
- Don't use gradients on any logo element
- Don't add drop shadows, outer glows, or any effect
- Don't rotate the lattice off its grid
- Don't put the accent stitch anywhere other than column 2, row 3
- Don't pair the wordmark with another typeface

---

## Color palette

### Primary — Plum
The brand's anchor color. Used for the logo, primary buttons, headers,
key navigation elements, and brand surfaces.

| Token       | Hex       | Use                                    |
|-------------|-----------|----------------------------------------|
| Plum 50     | #F4E6F0   | Subtle tinted backgrounds, badge fills |
| Plum 200    | #D9B8D2   | Dividers on dark, dark-mode text       |
| Plum 500    | #8E3F80   | Mid-tone accents, hover states         |
| Plum 700    | #6B2A60   | Secondary brand surfaces               |
| Plum 900    | #4A1942   | PRIMARY — logo, buttons, headings      |

### Accent — Peach
The brand's single highlight color. Used sparingly: active states, the live
agent indicator, key calls-to-action, important highlights.

Rule: Peach should appear in at most 5-10% of any given screen. It's a
spotlight, not a wash.

| Token       | Hex       | Use                                    |
|-------------|-----------|----------------------------------------|
| Peach 50    | #FBF1E8   | Tool-call backgrounds, info surfaces   |
| Peach 200   | #F4D4BE   | Tool-call borders, subtle accents      |
| Peach 500   | #E8A87C   | Decorative accent on dark backgrounds  |
| Peach 700   | #D97757   | PRIMARY ACCENT — active states, CTAs   |
| Peach 900   | #B85831   | Text on peach backgrounds              |

### Neutrals — Warm grays
All neutrals carry a slight plum/warm undertone. Never use pure black
(#000) or pure white (#FFF) anywhere in the product.

| Token       | Hex       | Use                                    |
|-------------|-----------|----------------------------------------|
| Ink         | #1F1A1D   | Primary text                           |
| Smoke       | #5C5358   | Secondary text, captions               |
| Mist        | #B8AFB3   | Borders, disabled states, hints        |
| Linen       | #EFEAEC   | Surface dividers, hairlines            |
| Cream       | #FAF6F4   | App background (NOT white)             |

### Semantic colors
Used sparingly, only when meaning is functional.

| Token       | Hex       | Use                                    |
|-------------|-----------|----------------------------------------|
| Success     | #6B8E5A   | Confirmations, completed states        |
| Success bg  | #F0E8DD   | Success message backgrounds            |
| Warning     | #C28B2E   | Cautions, attention needed             |
| Warning bg  | #F5E6D3   | Warning message backgrounds            |
| Danger      | #A8463A   | Errors, destructive actions            |
| Danger bg   | #F4DDD8   | Error message backgrounds              |
| Info        | #3E6478   | Neutral informational                  |
| Info bg     | #DDE5E8   | Info message backgrounds               |

### Dark mode equivalents

| Light token | Dark token  | Dark hex   |
|-------------|-------------|------------|
| Cream       | Deep plum   | #1A0F18    |
| White       | Charcoal    | #2A1E26    |
| Ink         | Linen       | #EFEAEC    |
| Smoke       | Mist        | #B8AFB3    |
| Plum 900    | Plum 200    | #D9B8D2    |
| Peach 700   | Peach 500   | #E8A87C    |

---

## Typography

### Type families

**Fraunces** (display, marketing, splash, wordmark)
- Variable font with optical sizing
- Use weights 400 (regular) and 500 (medium) only
- Use only at sizes 24px and above
- Always with tight letter-spacing (-0.5px to -1.5px)
- Source: Google Fonts (free, open-source)

**Inter** (all UI text)
- Use weights 400 (regular) and 500 (medium) only
- Never use 600+ weights in body UI (too heavy)
- On Android, fallback to Roboto
- On iOS, fallback to SF Pro Text
- Source: Google Fonts (free, open-source)

**JetBrains Mono** (code, tool calls, system prompts)
- Use weight 400 only
- Reserve for technical surfaces — tool call blocks, prompt editor,
  code snippets, technical metadata
- Source: Google Fonts (free, open-source)

### Type scale

| Style       | Family    | Size  | Weight | Line height | Letter-spacing |
|-------------|-----------|-------|--------|-------------|----------------|
| Display     | Fraunces  | 44px  | 500    | 1.1         | -1.5px         |
| H1          | Inter     | 28px  | 500    | 1.2         | -0.5px         |
| H2          | Inter     | 20px  | 500    | 1.3         | normal         |
| H3          | Inter     | 16px  | 500    | 1.4         | normal         |
| Body        | Inter     | 15px  | 400    | 1.5         | normal         |
| Caption     | Inter     | 13px  | 400    | 1.45        | normal         |
| Overline    | Inter     | 11px  | 500    | 1.2         | 1.5px (caps)   |
| Code        | JB Mono   | 13px  | 400    | 1.5         | normal         |

### Casing rules
- Sentence case for all UI text and headings
- UPPERCASE only for overlines (with letter-spacing applied)
- Never Title Case
- Never ALL CAPS for body text

---

## Voice and tone

### Three voice rules

**1. Direct, not chirpy.**
- ✓ "7 emails need reply"
- ✗ "You've got 7 emails that need your attention!"

**2. Specific, not vague.**
- ✓ "Food spending up 38% this month"
- ✗ "Your spending has changed"

**3. First person sparingly.**
- The agent says "I" only when taking responsibility ("I drafted three replies").
- Never use "we" for the platform.

### Words we use
- Local, private, on-device, woven, knit, stitched, your, yours
- Agent (not bot, not assistant unless context requires)
- Knowledge base (not corpus, not RAG to end users)
- Tools (not actions, not functions to end users)

### Words we avoid
- AI-powered (every product is; it's empty)
- Magic, wizardry, mind-reading (overpromises)
- Empower, unleash, supercharge (corporate slop)
- Revolutionary, game-changing, paradigm (clichés)

### Microcopy examples

**Loading states:**
- ✓ "Reading your statement"
- ✓ "Looking through last month"
- ✗ "Working my magic!"
- ✗ "Just a moment, please!"

**Empty states:**
- ✓ "Your agents will appear here. Browse the marketplace to find one,
  or build your own."
- ✗ "Nothing here yet! Get started by adding an agent."

**Confirmations:**
- ✓ "Sent to Priya."
- ✗ "Successfully sent your message!"

**Errors:**
- ✓ "Couldn't reach the bank. Try again in a minute."
- ✗ "Oops! Something went wrong."

---

## Spacing and layout

### Spacing scale (px)
4, 8, 12, 16, 20, 24, 32, 40, 48, 64, 80, 96

Use multiples of 4 only. Never odd-pixel spacing.

### Component padding
- Buttons: 12px vertical, 20px horizontal
- Cards: 16px all sides (compact), 24px (relaxed)
- Input fields: 12px vertical, 14px horizontal
- List rows: 12px vertical, 16px horizontal
- Sheet/modal: 24px all sides

### Border radius
- Small (badges, pills): 10-12px
- Medium (buttons, inputs): 10px
- Large (cards): 14-16px
- Extra large (sheets, hero containers): 24px
- Circle (avatars, accent dots): 50%

### Border weights
- Hairline (default): 0.5px
- Standard: 1px
- Focus/active: 2px (only on focused inputs and selected cards)

Never use borders heavier than 2px anywhere in the product.

---

## Logo files

The /assets/ folder contains:
- knit_logo_horizontal.svg (lattice + wordmark, side-by-side)
- knit_logo_stacked.svg (lattice above wordmark)
- knit_logo_mark.svg (lattice only, for app icon)
- knit_logo_wordmark.svg (text only)
- knit_logo_horizontal_dark.svg (dark mode variant)
- knit_app_icon_1024.svg (App Store / Play Store)
- knit_app_icon_512.svg (Play Store fallback)
- knit_favicon.svg (32px web)

All logo files are SVG and can be scaled to any size without quality loss.

---

## Approved logo combinations

1. **Horizontal lockup** — lattice on left, wordmark on right
   Use for: website headers, marketing materials, splash screens

2. **Stacked lockup** — lattice on top, wordmark centered below
   Use for: app launch, social media profile pictures

3. **Wordmark only** — just "Knit" in typography
   Use for: minimal contexts, app store name, contracts

4. **Mark only** — just the stitch lattice
   Use for: app icon, favicon, notification icon, watermarks

5. **Tagline lockup** — wordmark with "Local AI. Woven in." below
   Use for: marketing hero, business cards, official documents

---

## Brand applications

### App icon
Cream background (#FAF6F4), 3×4 stitch lattice centered, Plum 900 stitches
with one Peach 700 accent stitch at column 2, row 3. No wordmark in icon.

### Splash screen
Cream background. Stitch lattice animates in (weave-in motion) followed by
wordmark fading in below. Tagline appears last in Smoke (#5C5358) overline
style. Total animation: 1.2 seconds.

### Notification icon (Android)
Monochrome mark only, white on transparent. Android handles tinting.

### Push notifications
Title in Inter 14px medium. Body in Inter 13px regular. Icon: monochrome
mark. Avoid more than 60 characters in the body.

### Marketing site
Hero uses Fraunces 44px+ for the headline. Body in Inter 16px with 1.6
line-height. Cream background. Plum primary, peach accent rule applies.

### Social media
Square posts: 1080×1080. Cream background. Generous whitespace (minimum
80px from edges). Wordmark + tagline lockup centered. Single peach
accent element (a stitch, a dot, an underline).

---

## End of brand guidelines
