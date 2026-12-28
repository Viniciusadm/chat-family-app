package com.archieapps.chatapp

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.archieapps.chatapp.ui.theme.Colors
import com.archieapps.chatapp.ui.theme.MEMBER_TONES
import com.archieapps.chatapp.ui.theme.darkColors
import com.archieapps.chatapp.ui.theme.familyColors
import com.archieapps.chatapp.ui.theme.lightColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorsTest {
    @Test
    fun `texto tem contraste minimo nos dois temas`() {
        for ((theme, colors) in listOf("claro" to lightColors, "escuro" to darkColors)) {
            for ((name, text, surface) in pairs(colors)) {
                val ratio = contrast(text, surface)
                assertTrue("$theme: $name tem contraste $ratio", ratio >= 4.5f)
            }
        }
    }

    @Test
    fun `cada pessoa da familia recebe uma cor diferente`() {
        val family = (1..MEMBER_TONES).associate { "id-$it" to "Pessoa $it" }
        assertEquals(MEMBER_TONES, familyColors(family).values.toSet().size)
        assertEquals(MEMBER_TONES + 1, familyColors(family + ("id-9" to "Pessoa 9")).size)
    }

    private fun pairs(colors: Colors): List<Triple<String, Color, Color>> = buildList {
        for (surface in listOf(colors.background, colors.card, colors.muted)) {
            add(Triple("texto", colors.foreground, surface))
            add(Triple("texto secundário", colors.mutedForeground, surface))
            add(Triple("destaque", colors.primary, surface))
            add(Triple("perigo", colors.destructive, surface))
        }
        add(Triple("campo", colors.inputPlaceholder, colors.field))
        add(Triple("botão", colors.actionForeground, colors.action))
        add(Triple("botão desabilitado", colors.primary, colors.primaryTintStrong))
        add(Triple("botão de perigo", colors.dangerForeground, colors.danger))
        for (surface in listOf(colors.bubbleSelf, colors.bubbleSelfInset.compositeOver(colors.bubbleSelf))) {
            add(Triple("balão próprio", colors.bubbleSelfForeground, surface))
            add(Triple("horário próprio", colors.bubbleSelfMuted, surface))
        }
        add(Triple("falha no balão próprio", colors.bubbleSelfDanger, colors.bubbleSelf))
        for (surface in listOf(colors.bubbleOther, colors.bubbleOtherInset)) {
            add(Triple("balão recebido", colors.bubbleOtherForeground, surface))
            add(Triple("horário recebido", colors.timestamp, surface))
            for (tone in colors.members) add(Triple("nome", tone.text, surface))
        }
        for (tone in colors.members) add(Triple("avatar", Color.White, tone.fill))
    }

    private fun contrast(first: Color, second: Color): Float {
        val (dark, light) = listOf(first.luminance(), second.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }
}
