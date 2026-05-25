# Knit — Screen Patterns Specification

This document specifies every major screen and component pattern in the Knit
app. Use this alongside the design tokens (02_design_tokens.json) and
component library (08_component_library.md) to build screens consistently.

---

## Universal layout principles

### Page structure
Every screen follows the same vertical structure:

  ┌─────────────────────────────────┐
  │  STATUS BAR (Android, OS)       │
  ├─────────────────────────────────┤
  │  TOP NAV (24-56px)              │
  │  - Title or breadcrumb on left  │
  │  - Action on right              │
  ├─────────────────────────────────┤
  │  CONTENT (scrollable)           │
  │  - Padding: 20px horizontal     │
  │  - Vertical rhythm: 16-24px     │
  │                                  │
  │                                  │
  ├─────────────────────────────────┤
  │  BOTTOM NAV (60-72px)           │
  │  OR ACTION BAR (when needed)    │
  └─────────────────────────────────┘

### Safe areas
- Top: respect status bar + 16px
- Bottom: respect navigation bar + 16px
- Sides: minimum 20px padding from edges
- Touch targets: minimum 44×44px (Material guidelines)

### Background hierarchy
- App background: Cream (#FAF6F4)
- Card surfaces: White (#FFFFFF) with hairline border
- Tinted surfaces: Plum 50 (#F4E6F0) for brand emphasis
- Tinted surfaces: Peach 50 (#FBF1E8) for tool calls and observations
- Subtle surfaces: Linen (#EFEAEC) for grouped sections

---

## Screen: Home

The primary surface users see when they open Knit.

### Layout
- Status bar visible
- Greeting block (40px top padding, 20px sides)
  - Overline: "GOOD MORNING" or contextual greeting
  - H1 in Fraunces: "What needs you today?"
- Briefing card (full-width minus 20px sides, 16px top margin)
  - Background: Plum 900
  - Padding: 16px
  - Overline (peach): "BRIEFING"
  - Body (cream): Summary of pending items
  - CTA: "Tap to review →" in peach
- "Your agents" section
  - Section header row (12px vertical margin)
    - Title: "Your agents" in 13px medium
    - "See all" link in plum, right-aligned
  - Agent cards (vertical stack, 10px gap)
    - See "Agent card" pattern below
- "On this device" section
  - Section header (margin-top: 16px)
  - Model card (full-width)
    - Background: Plum 50
    - Padding: 14px
    - Peach dot (8px) + model name + status
    - "Switch" link, right-aligned
- Bottom navigation (4 tabs)

### Bottom navigation tabs
1. Home (stitch lattice icon)
2. Discover (search icon)
3. Chats (chat bubble icon)
4. Settings (gear icon)

Active tab: Plum 900 icon and label
Inactive tabs: Smoke icon and label

---

## Screen: Chat

The conversation interface for any agent.

### Layout
- Top nav (56px)
  - Back arrow (left)
  - Agent icon (32px, rounded 8px, color-tinted)
  - Agent name (16px medium) + model status (11px secondary) stacked
  - Optional menu icon (right)
- Conversation area (scrollable, fills remaining space)
  - Padding: 16px sides, 12px between turns
  - Turns alternate left (assistant) and right (user)
  - Tool calls appear as separate visual blocks between turns
- Input bar (60px, fixed bottom)
  - Plus icon (left, 36px touch target) for attachments
  - Text input (flex 1, rounded pill, mist border)
  - Send button (40px circle, plum primary)

### Turn types

**User turn:**
- Right-aligned
- Background: Plum 50 (#F4E6F0)
- Text color: Plum 900
- Border radius: 18px 18px 4px 18px (sharp tail corner)
- Max width: 75% of conversation width

**Assistant turn:**
- Left-aligned
- Background: White
- Border: 0.5px Linen
- Text color: Ink
- Border radius: 18px 18px 18px 4px (sharp tail corner)
- Max width: 85% of conversation width

**Tool call:**
- Left-aligned, indented slightly
- Background: Peach 50
- Border: 0.5px Peach 200
- Border radius: 10px (sharper than chat bubbles, more rectangular)
- Text: JetBrains Mono 11px in Peach 900
- Structure:
  - Line 1: ✓ icon + tool name (medium weight)
  - Line 2: arguments as JSON (slightly muted)
- Max width: 85% of conversation width

**Streaming animation:**
- Three dots in assistant bubble while generating
- Wave-translation animation (not opacity pulse)
- Plum 900 color, 200ms cycle per dot

### Suggested follow-ups
After an assistant turn completes, optionally show 1-3 outline pill buttons
with suggested next questions. Tap sends as new user message.

---

## Screen: Briefing

The watchdog summary surface — typically opened from the home briefing card.

### Layout
- Header band (full-width)
  - Background: Plum 900
  - Padding: 20px
  - Lattice icon (16px, peach 500)
  - Overline (peach 500): "YOUR BRIEFING"
  - Date in Fraunces 24px (cream)
  - Subtitle: "3 things need your eye"
- Drafts section
  - Overline label: "DRAFTS AWAITING APPROVAL"
  - Draft cards (vertical stack)
- Watchdog observations section
  - Overline label: "WATCHDOGS NOTICED"
  - Observation cards (vertical stack)

### Draft card
- Background: White
- Border: 0.5px Linen
- Border radius: 14px
- Padding: 14px
- Structure:
  - Header row
    - Title (13px medium, Ink)
    - Subtitle (11px Smoke)
    - Category badge (Inbox, Bill, Message, Calendar) right-aligned
  - Preview block
    - Background: Cream (#FAF6F4)
    - Border-left: 2px Peach 700
    - Padding: 10px
    - Italic body in 12px, max 3 lines
  - Action row (3 buttons)
    - Primary (flex 1): "Approve & send" in plum
    - Secondary: "Edit" outline
    - Tertiary: "Skip" subdued

### Observation card
- Background: Peach 50
- Border: 0.5px Peach 200
- Border radius: 14px
- Padding: 14px
- Structure:
  - Title (13px medium, Peach 900)
  - Body (12px, Peach 900 lighter)
  - No buttons (passive observation)

---

## Screen: Agent marketplace

### Layout (list view)
- Top nav
  - Title: "Discover"
  - Search icon (right)
- Featured carousel (horizontal scroll, optional)
  - Cards 280px wide × 180px tall
- Categories grid
  - 2 columns
  - Each tile: square, Plum 50 background
  - Icon (24px, Plum 700) + category name + agent count
- Trending section
  - Overline header
  - Vertical list of agent rows
- "New this week" section

### Layout (detail view)
- Top nav: back arrow + agent name
- Hero section
  - Icon (96px, large rounded square)
  - Agent name (H1)
  - Creator name (caption, smoke)
  - Stat row: installs, rating (stars), category
- Description (body text, 16px)
- "What it does" section
  - Bulleted list of capabilities
- "Permissions" section
  - List of required permissions with explanations
- "Examples" section
  - Sample conversation cards
- "Reviews" section
  - Top 3 reviews + "See all"
- "Version history" section (collapsible)
- Fixed bottom action bar
  - Background: Cream with top border
  - Install button (plum primary, full-width minus 40px padding)
  - "12 MB · No network required" below in caption

---

## Screen: Agent creation flow

5-step wizard. Each step is its own screen with consistent layout.

### Universal step layout
- Top nav
  - Cancel (left)
  - "Step N of 5" centered
  - Skip (right, optional)
- Progress pill row
  - 5 horizontal pills with step labels
  - Current step: filled plum
  - Completed steps: outline plum with checkmark
  - Future steps: outline mist
- Step content (form area, scrollable)
- Bottom action bar
  - Back (outline, left)
  - Next or Save (plum primary, right)

### Step 1: Basics
- Name input
- Description textarea (3 lines)
- Icon picker (grid of 12 preset icons + color)
- Category dropdown
- Languages multi-select

### Step 2: System prompt
- Template variable helper (top, expandable)
- Code-style editor
  - Background: White
  - Border: dashed Peach 200 when focused
  - Font: JetBrains Mono 14px
  - Line numbers in Mist
  - Token counter in bottom-right
- Lint warnings appear below (yellow)

### Step 3: Tools
- Tool list (vertical, checkbox rows)
- Each tool:
  - Checkbox (left)
  - Name (14px medium)
  - Description (13px Smoke)
  - Permission badge (right)
- Selected tools highlight with Peach 50 background

### Step 4: Knowledge base
- Drop zone (large dashed border, Plum 50 background)
  - Icon + "Drop files here or tap to browse"
  - Accepted formats listed below
- Uploaded files list
  - File icon + name + size
  - Progress bar during ingestion
  - Chunk count after ingestion: "1,847 chunks woven in"
  - X to remove

### Step 5: Test
- Embedded chat interface (50% screen height)
- Same agent configuration, real model
- "Publish" button replaces "Next" in action bar

---

## Screen: Settings

### Layout
- Top nav: "Settings"
- Scrollable list of grouped sections

### Group pattern
- Overline label (12px medium uppercase, Smoke)
- Rounded container (white, 14px radius)
- Rows separated by 0.5px Linen hairlines (no padding above/below)

### Row types

**Navigation row:**
- Label (left)
- Optional value text (right, Smoke)
- Chevron icon (far right)
- Height: 48px

**Toggle row:**
- Label (left)
- Native Android toggle (right, plum when on)
- Height: 56px

**Selection row:**
- Label (left)
- Current value (right, Plum 900)
- Height: 48px

**Destructive row:**
- Label in Danger color
- No chevron
- Separate group at bottom of settings
- Height: 48px

### Special sections

**On this device** (full-width plum-tinted card)
- Current model name + version
- Storage used / available
- "Switch model" button
- "Unload now" button

**Privacy receipt** (list of data flow facts)
- Each row: icon (lock or cloud) + statement
- Examples:
  - 🔒 Conversations: stays on this device
  - 🔒 Knowledge bases: stays on this device
  - ☁️ Agent install list: synced (if enabled)
  - ☁️ Crash reports: sent (if enabled)

**Background activity** (watchdog management)
- List of active watchdogs
- Each with toggle and frequency setting
- "Disable all background work" master toggle

---

## Modal: Permission request

A bottom sheet that slides up when an agent first needs a sensitive permission.

### Layout
- Height: ~55% of screen
- Border radius: 24px (top corners only)
- Background: Cream
- Padding: 24px
- Structure:
  - Drag handle (small mist pill, top-center)
  - Header row
    - Agent icon (48px)
    - Agent name + "wants permission to:" (14px Smoke)
  - Permission title (Fraunces 20px medium)
  - Explanation paragraph (body)
  - "Will / Won't" two-column block
    - Left: ✓ items in Success green
    - Right: ✗ items in Mist
  - Action stack (bottom)
    - "Allow while using" (plum primary, full-width)
    - "Allow once" (outline, full-width)
    - "Don't allow" (text-only, centered)

---

## Modal: Model switcher

Bottom sheet for switching between downloaded models.

### Layout
- Height: ~60% of screen
- Same container styling as permission modal
- Title: "Switch model"
- Subtitle: "Some agents work better with larger models"
- Model list (vertical cards)
  - Each card:
    - Model name (16px medium)
    - Size + RAM requirement (13px Smoke)
    - Status indicator (right side)
      - Peach dot: currently loaded
      - Plum outline circle: downloaded, not loaded
      - Download icon: not downloaded
- "Browse more models" link at bottom

---

## Component: Agent card (used everywhere agents appear)

### Layout
- Container: White, 0.5px Linen border, 14px radius, 12-14px padding
- Horizontal flex row
  - Icon (38-48px, rounded 10-12px, color-tinted background)
  - Content (flex 1, min-width 0)
    - Title row: name + optional status badge
    - Subtitle: description, truncated to 1-2 lines
    - Optional: bottom row of meta badges (RAG, tool count, size)
  - Optional: trailing element (count badge, chevron, action button)

### Variants

**Compact** (used in home screen, settings)
- Smaller icon (38px)
- Description: 1 line max
- Single trailing element

**Standard** (used in chat screen header, agent picker)
- Medium icon (44px)
- Description: 2 lines max
- Status indicators

**Detailed** (used in marketplace listing)
- Larger icon (48px)
- Description: 2-3 lines
- Meta badges row
- Install button or chevron

---

## Empty states

Universal pattern for any list, conversation, or surface with no content yet.

### Layout
- Centered vertically in available space
- Small illustration (80-100px) at top
  - Knit stitch motif: 10-15 stitches in loose arrangement
  - Plum primary, one peach accent stitch
- Header (Fraunces 20px medium): friendly statement
- Description (15px Smoke): explains what should happen here
- Primary action button (plum)

### Example copy

**Empty agent library:**
- Header: "No agents yet"
- Body: "Your agents will appear here. Browse the marketplace or build your own."
- CTA: "Discover agents"

**Empty conversations:**
- Header: "Quiet for now"
- Body: "Tap an agent to start a conversation. Everything stays on your phone."
- CTA: "View agents"

**Empty briefing:**
- Header: "All caught up"
- Body: "Your watchdogs haven't found anything new. Check back later."
- CTA: (none, or "Set up a watchdog")

---

## Loading states

### Full-screen loading (model loading from cold)
- Centered Knit lattice
- Stitches animate in one at a time (weave-in motion)
- Peach accent stitch appears last
- Below: model name + progress bar
- Caption: "Reading the model into memory..."

### Inline loading (within a card or section)
- Three dots in chat bubble (translate-wave animation)
- Skeleton shimmer for card placeholders (mist background, slow pulse)

### Knowledge ingestion progress
- Progress bar with stitch-fill metaphor
- Numeric count: "1,247 of 1,847 chunks woven in"
- Estimated time remaining if > 10 seconds

---

## Motion primitives

### Weave-in
- Used for: splash, model load, significant transitions
- Stitches translate from off-screen left, one at a time, 50ms stagger
- Total: 600-800ms for full lattice

### Stitch-thread
- Used for: tool calls appearing in chat
- Single SVG path that draws itself along a knit stitch shape
- Duration: 400ms, ease-out
- Color: Peach 700

### Pulse-thread
- Used for: active indicators (loaded model dot, active agent)
- Opacity oscillates 0.7 → 1.0 → 0.7
- Duration: 2000ms per cycle
- Easing: ease-in-out

### Slide-up modal
- Bottom sheets enter with translate-Y 100% → 0
- Duration: 300ms
- Easing: cubic-bezier(0.0, 0.0, 0.2, 1) (decelerate)

### Tap feedback
- Subtle scale to 0.97 on press
- Duration: 100ms in, 150ms out
- Standard easing

---

## End of screen patterns specification
