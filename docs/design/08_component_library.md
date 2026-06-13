# Knit — Component Library

Every reusable UI component in the Knit design system. Each component has
its anatomy, variants, states, and usage rules.

---

## Buttons

### Primary button
- Background: Plum 900
- Text color: Cream
- Padding: 12px vertical, 20px horizontal
- Border radius: 10px
- Font: Inter 14px medium
- Hover/press: Plum 700 background
- Disabled: Linen background, Mist text

### Secondary button
- Background: transparent
- Text color: Plum 900
- Border: 1px Plum 900
- Same padding and radius as primary
- Hover: Plum 50 background

### Tertiary button (text only)
- Background: transparent
- Text color: Plum 900
- No border
- Padding: 12px vertical, 16px horizontal
- Hover: Plum 50 background

### Accent CTA button (use sparingly)
- Background: Peach 700
- Text color: Cream
- Use only for highest-priority actions
- Don't use more than one per screen

### Icon button
- 40px × 40px touch target
- Centered icon, 20-22px
- No background by default
- Hover: Linen background, 50% radius (circle)

### Button sizes
- Small: 8px vertical, 14px horizontal, 13px text
- Default: 12px vertical, 20px horizontal, 14px text
- Large: 14px vertical, 24px horizontal, 15px text

---

## Inputs

### Text input
- Background: White
- Border: 1px Mist
- Border radius: 10px
- Padding: 12px vertical, 14px horizontal
- Font: Inter 14px regular
- Text color: Ink
- Placeholder color: Mist

### States
- Default: 1px Mist border
- Hover: 1px Smoke border
- Focused: 2px Plum 900 border, no outline
- Disabled: Linen background, Mist text
- Error: 1px Danger border

### Chat input (special)
- Border radius: 22px (pill)
- Right edge connects to send button
- Send button: 40px × 40px circle, Plum 900 background

### Textarea
- Same styling as text input
- Min height: 80px
- Resize: vertical only
- Auto-grow up to 200px max

### Search input
- Search icon (left, 18px, Smoke)
- Padding: 12px vertical, 14px horizontal + 32px left for icon
- Otherwise same as text input

---

## Badges and pills

### Status badge
- Padding: 4px vertical, 10px horizontal
- Border radius: 12px (pill)
- Font: Inter 11px medium
- No border

### Color variants

| Variant      | Background  | Text        | Use                          |
|--------------|-------------|-------------|------------------------------|
| Plum         | Plum 50     | Plum 900    | Brand-related, "RAG enabled" |
| Peach        | Peach 50    | Peach 900   | "Active", "Live"             |
| Neutral      | Linen       | Smoke       | "Tools", "Local only"        |
| Info         | Info bg     | Info        | Informational tags           |
| Success      | Success bg  | Success     | Completed, approved          |
| Warning      | Warning bg  | Warning     | Needs review                 |
| Danger       | Danger bg   | Danger      | Errors, blocked              |

### Count badge (numeric)
- Same styling as status badge
- Includes a number ("3 new", "12 tools")
- Often combined with a noun

### Removable chip
- Same styling as badge
- Includes X icon on right
- Used for filters, selected tags

---

## Cards

### Standard card
- Background: White
- Border: 0.5px Linen
- Border radius: 14px
- Padding: 14-16px

### Tinted card
- Plum tinted: Plum 50 background, no border
- Peach tinted: Peach 50 background, 0.5px Peach 200 border
- Used for emphasized content (briefing, observations)

### Interactive card
- Same as standard card
- Hover: 0.5px Smoke border
- Press: scale(0.98), 100ms
- Cursor: pointer

### Card with media
- Image at top (16:9 ratio, top corners rounded)
- Content below with same padding

---

## Lists and rows

### List row (vertical stack pattern)
- Height: 48-56px (depending on content)
- Padding: 12-16px horizontal
- Border bottom: 0.5px Linen (except last row)
- Hover: Linen background

### Row anatomy
- Leading element (optional): icon, avatar, or checkbox
- Main content: title + optional subtitle
- Trailing element (optional): value, badge, chevron, or action

### Avatar / icon container
- Size variants: 32px, 38px, 44px, 48px
- Border radius: 8-12px (rounded square) or 50% (circle)
- Background: color-tinted (matches icon color family)
- Icon centered, ~60% of container size

---

## Chat bubbles

### User bubble
- Background: Plum 50
- Text color: Plum 900
- Padding: 10px 14px
- Border radius: 18px 18px 4px 18px (sharp tail at bottom-right)
- Max width: 75% of conversation width
- Aligned: right

### Assistant bubble
- Background: White
- Border: 0.5px Linen
- Text color: Ink
- Padding: 10px 14px
- Border radius: 18px 18px 18px 4px (sharp tail at bottom-left)
- Max width: 85%
- Aligned: left

### Tool call bubble
- Background: Peach 50
- Border: 0.5px Peach 200
- Border radius: 10px (rectangular, more "code-like")
- Text: JetBrains Mono 11px, Peach 900
- Padding: 8px 12px
- Two lines: tool name (medium) + arguments JSON (regular)

### System message
- Centered horizontally
- No bubble background
- Text: caption size, Smoke color
- Used for: "Conversation saved", "Switched to Qwen 3B"

---

## Navigation

### Bottom navigation bar
- Height: 64px
- Background: White
- Top border: 0.5px Linen
- 4 tabs evenly distributed
- Each tab: icon (22px) + label (10px medium)
- Active: Plum 900 icon + label
- Inactive: Smoke icon + label
- No animations between tabs (just instant)

### Top navigation bar
- Height: 56px
- Background: Cream (matches app background)
- Padding: 16px horizontal
- Left: back arrow (24px) or page title
- Center: page title (when no back arrow) or breadcrumb
- Right: 1-2 action icons (24px each)

### Tab bar (inline tabs)
- Horizontal scrollable
- Each tab: padding 12px horizontal, 16px vertical
- Active tab: Plum 900 underline (2px), Plum 900 text
- Inactive tab: Smoke text, no underline
- Bottom border for the whole bar: 0.5px Linen

---

## Modals and sheets

### Bottom sheet
- Slides up from bottom
- Top corners: 24px radius
- Drag handle at top: 36px × 4px pill, Mist color
- Background: Cream
- Padding: 24px (except top, accounts for handle)
- Backdrop: Ink with 50% opacity
- Tap backdrop to dismiss

### Full-screen modal
- Slides up from bottom (full height)
- Top nav with close (X) on left
- Same content rules as regular screen

### Confirmation dialog
- Centered, max 320px wide
- Background: White
- Border radius: 16px
- Padding: 24px
- Title (H3) + body + 2 buttons (stacked)
- Primary action: plum
- Secondary action: outline or text

### Toast / snackbar
- Slides up from bottom (above bottom nav)
- 40px from bottom edge
- Background: Ink (dark)
- Text: Cream
- Padding: 12px 16px
- Border radius: 12px
- Auto-dismiss after 3-5 seconds
- Optional action link in Peach 500

---

## Form patterns

### Form group
- Vertical stack
- Label above input
- 6px gap between label and input
- 20px gap between form groups
- Helper text below input (12px Smoke)
- Error text below input (12px Danger)

### Field label
- Font: Inter 12px medium
- Color: Smoke
- Text-transform: none (use sentence case)

### Toggle (switch)
- Use native Android toggle
- Active color: Plum 900
- Inactive: Mist

### Checkbox
- 18px × 18px
- Border: 1px Mist
- Border radius: 4px
- Checked: Plum 900 background, white check icon
- Disabled: Linen background

### Radio button
- 18px × 18px circle
- Border: 1px Mist
- Selected: Plum 900 outer ring + dot
- Disabled: Mist outer, no dot

---

## Status indicators

### Active dot (peach)
- 8px circle
- Peach 700
- Pulse animation (2s cycle)
- Used for: loaded model, active agent

### Status pill
- 8-10px circle next to text
- Color encodes state
- Green: ready, online
- Amber: warning, processing
- Red: error, offline

### Progress bar
- Height: 4px
- Track: Linen
- Fill: Plum 900
- Border radius: 2px (pill)
- Optional label above/below

### Spinner
- 16-24px depending on context
- Color: Plum 900
- Rotation: 1.5s linear infinite

### Skeleton loader
- Background: Linen
- Subtle pulse animation (1.5s)
- Match shape of content being loaded

---

## Tooltips and popovers

### Tooltip
- Triggered on long-press (mobile) or hover (web)
- Background: Ink
- Text: Cream
- Padding: 8px 12px
- Border radius: 8px
- Max width: 240px
- Small arrow pointer toward trigger
- Font: 12px regular

### Popover
- Triggered on tap (mobile)
- Background: White
- Border: 0.5px Linen
- Border radius: 12px
- Padding: 12px 16px
- Max width: 280px
- Optional title (medium 14px) + body

---

## Special components

### Agent card
See "Screen patterns" doc — used across many screens with variants for
compact, standard, and detailed contexts.

### Draft card
See "Screen patterns" doc — used in the briefing screen for approve/edit/skip.

### Knowledge file row
- Horizontal layout
- File icon (24px, Smoke)
- Filename (14px medium)
- File size (12px Smoke)
- Status (right): progress bar OR "X chunks" badge OR remove X
- Padding: 12px vertical, 16px horizontal

### Tool selection row
- Checkbox (left)
- Tool name (14px medium)
- Description (12px Smoke, max 1 line)
- Permission badge (right)
- Background changes to Peach 50 when selected

### Code block
- Background: Linen
- Border radius: 10px
- Padding: 12px
- Font: JetBrains Mono 13px
- Color: Ink
- Optional copy button (top-right)
- Optional line numbers in Mist (left margin)

### Quote / preview block
- Background: Cream (slightly different from container)
- Border-left: 2px Peach 700
- Padding: 10px 12px
- Font: Inter 13-14px italic
- Used for: email previews, quoted text

---

## Iconography

### Icon system
- Outline style only (no filled icons)
- 2px stroke weight default
- Rounded line caps and joins
- Source: Tabler Icons, Lucide, or custom

### Standard sizes
- 14px: inline with caption text
- 18px: inline with body text
- 20px: standalone in lists
- 22px: bottom nav
- 24px: top nav, primary actions
- 32px: section headers
- 48-96px: hero illustrations

### Color rules
- Match text color of surrounding context
- Use Plum 900 for primary actions
- Use Smoke for secondary/decorative
- Use semantic colors only when icon conveys that meaning

---

## Spacing and layout helpers

### Stack (vertical layout)
- Use 8, 12, 16, 24, 32px gaps
- 16px is the default for "natural" rhythm
- 24px between distinct sections

### Inline (horizontal layout)
- Use 6, 8, 12px gaps
- 8px is the default

### Container widths
- Mobile screens: full width minus 20px padding
- Modal content: max 480px wide, centered
- Web marketing: max 1200px wide, centered

### Section dividers
- Use 0.5px Linen horizontal rule
- 16px vertical margin around dividers
- Don't overuse — let whitespace separate when possible

---

## End of component library
