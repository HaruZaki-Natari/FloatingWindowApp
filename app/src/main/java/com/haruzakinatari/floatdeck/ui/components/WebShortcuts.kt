package com.haruzakinatari.floatdeck.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.data.SearchProvider
import com.haruzakinatari.floatdeck.data.WebAddress
import com.haruzakinatari.floatdeck.data.WebShortcut
import com.haruzakinatari.floatdeck.ui.theme.DeckColors

/** One round button per site that opens in a floating web window. */
@Composable
fun WebShortcutRow(onOpen: (String) -> Unit, tagPrefix: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth()) {
        WebShortcut.entries.forEach { shortcut ->
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onOpen(shortcut.url) }
                    .testTag("$tagPrefix:${shortcut.name.lowercase()}")
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Color(shortcut.color)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(shortcut.icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(shortcut.label),
                    style = MaterialTheme.typography.labelMedium,
                    color = DeckColors.OnSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Where any address or search can be typed. */
@Composable
fun AddressField(onOpen: (String) -> Unit, modifier: Modifier = Modifier, searchProvider: SearchProvider = SearchProvider.GOOGLE) {
    var text by remember { mutableStateOf("") }

    fun go() {
        val url = WebAddress.fromInput(text, searchProvider) ?: return
        text = ""
        onOpen(url)
    }

    Row(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(CircleShape)
            .background(DeckColors.SurfaceHigh)
            .border(1.dp, DeckColors.Outline, CircleShape)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f)) {
            if (text.isEmpty()) {
                Text(
                    stringResource(R.string.web_address_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = DeckColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = DeckColors.OnSurface),
                cursorBrush = SolidColor(DeckColors.Primary),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { go() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("web-address"),
            )
        }
        IconButton(onClick = ::go, modifier = Modifier.testTag("web-go")) {
            Icon(painterResource(R.drawable.ic_forward), stringResource(R.string.web_open), tint = DeckColors.Primary)
        }
    }
}
