package com.archieapps.chatapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.archieapps.chatapp.R
import com.archieapps.chatapp.ui.theme.Theme

@Composable
fun EnlargedPhoto(photoUrl: String?, visible: Boolean, closeTop: Dp, modifier: Modifier = Modifier, onClose: () -> Unit) {
    val colors = Theme.colors
    Overlay(visible, onClose, background = colors.viewerBackdrop, backdropLabel = "Fechar foto") {
        LightStatusBarIcons()
        if (photoUrl != null) Photo(photoUrl, modifier, contentScale = ContentScale.Fit)
        Pressable(
            onClick = onClose,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = closeTop, end = 20.dp).size(44.dp),
            decoration = Modifier.background(colors.overlayLight, CircleShape),
            label = "Fechar foto",
            pressedAlpha = 1f,
        ) {
            Icon(R.drawable.ic_close, 28.dp, Color.White)
        }
    }
}
