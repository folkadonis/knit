package com.privateai.gallery.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.privateai.gallery.ui.theme.KnitTheme

/**
 * Renders an agent's icon as either a Material outlined icon (for known
 * built-in seeds whose role maps cleanly to a core compose-material icon)
 * or as text (for everyone else — custom user agents, language-letter
 * companion agents, agents without a natural Material equivalent).
 *
 * Why core icons only: material-icons-extended ships ~5K icons in a single
 * ~50MB AAR whose build-time transform OOMs on memory-constrained machines.
 * The trade-off: the icon swap only covers the most "obvious" agents
 * (chat, email, search, write, engineer, info) — the rest keep their emoji,
 * which still looks intentional given the warm Knit palette.
 */
@Composable
fun AgentIcon(
    agentId: String,
    emoji: String,
    boxSize: Dp = 36.dp,
    iconSize: Dp = 20.dp,
    tint: Color = KnitTheme.colors.plum900,
    background: Color = KnitTheme.colors.plum50,
    textStyle: TextStyle = KnitTheme.typography.h3,
) {
    Box(
        modifier = Modifier
            .size(boxSize)
            .clip(RoundedCornerShape(10.dp))
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        val materialIcon = materialIconForAgent(agentId)
        if (materialIcon != null) {
            Icon(
                imageVector = materialIcon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        } else if (isLanguageGlyph(emoji)) {
            // Tamil "த" / Hindi "ह" companion-agent letters look intentional
            // as type — don't try to replace them with a generic icon.
            Text(
                emoji,
                style = textStyle.copy(fontSize = (boxSize.value * 0.55).sp),
                color = tint,
            )
        } else if (emoji.isNotEmpty()) {
            // Custom user agents (and seeded agents without a Material match)
            // render whatever the spec says — usually an emoji.
            Text(emoji, style = textStyle, color = tint)
        } else {
            // Final fallback for an agent with no icon at all.
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/** Maps known seed-agent ids to icons that exist in core compose-material
 *  (no extended dependency). Returns null when the agent should fall back
 *  to its emoji — keeps the build lean and the icon set coherent. */
private fun materialIconForAgent(agentId: String): ImageVector? = when (agentId) {
    "seed-email-triage" -> Icons.Outlined.Email
    // seed-daily-briefing keeps its ☀️ emoji — no good core-Material match
    "seed-researcher" -> Icons.Outlined.Search
    "seed-writer" -> Icons.Outlined.Edit
    "seed-engineer" -> Icons.Outlined.Build
    "quick-chat" -> Icons.Outlined.Face
    else -> null  // quick-chat / my-doc / tutor / founder / tax / fitness → keep emoji
}

/** True if the given icon string is a single Devanagari / Tamil / CJK letter
 *  we should render as type rather than swap. Keeps the Hindi "ह" and Tamil
 *  "த" companion-agent indicators readable. */
private fun isLanguageGlyph(s: String): Boolean {
    if (s.length != 1) return false
    val code = s.codePointAt(0)
    return code in 0x0900..0x097F || // Devanagari
        code in 0x0B80..0x0BFF || // Tamil
        code in 0x4E00..0x9FFF // CJK Unified
}
