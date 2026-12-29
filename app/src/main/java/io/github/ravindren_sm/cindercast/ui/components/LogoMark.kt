package io.github.ravindren_sm.cindercast.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.R
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens

/** The Cindercast icon, clipped to a clean tvOS-style rounded tile, with the name beside it when [withName] is set. */
@Composable
fun LogoMark(modifier: Modifier = Modifier, size: Dp = 36.dp, withName: Boolean = true) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.S1), verticalAlignment = Alignment.CenterVertically) {
        Image(
            painterResource(R.drawable.ic_launcher),
            contentDescription = "Cindercast",
            modifier = Modifier.size(size).clip(RoundedCornerShape(size * 0.22f)),
        )
        if (withName) Text("Cindercast", style = Tokens.BodyLarge, color = Tokens.TextPrimary, maxLines = 1)
    }
}
