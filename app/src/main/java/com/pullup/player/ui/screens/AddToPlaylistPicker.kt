package com.pullup.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pullup.player.data.LocalPlaylist
import com.pullup.player.data.PlaylistKind
import com.pullup.player.data.TextGuard
import com.pullup.player.data.Track
import com.pullup.player.ui.LocalApp
import com.pullup.player.ui.theme.Dims
import com.pullup.player.ui.theme.PullTheme
import com.pullup.player.ui.theme.Typo
import com.pullup.player.ui.theme.pullShape

internal class PlaylistPickerState {
    var selectedId by mutableStateOf<String?>(null)

    fun backToList(): Boolean {
        if (selectedId == null) return false
        selectedId = null
        return true
    }
}

/** The chooser stays inside the song sheet; adding never changes the playback queue. */
@Composable
internal fun AddToPlaylistPicker(
    song: Track,
    onBack: () -> Unit,
    onAdded: (String) -> Unit,
    onCreate: () -> Unit,
    pickerState: PlaylistPickerState = remember(song.identity) { PlaylistPickerState() },
) {
    val app = LocalApp.current
    val c = PullTheme.colors
    val playlists by app.playlists.playlists.collectAsStateWithLifecycle()
    val choices = playlists.filter { it.kind == PlaylistKind.USER }
    var password by remember(song.identity, pickerState.selectedId) { mutableStateOf("") }
    var error by remember(song.identity, pickerState.selectedId) { mutableStateOf("") }
    val selected = choices.firstOrNull { it.id == pickerState.selectedId }

    fun add(playlist: LocalPlaylist) {
        if (app.playlists.addSong(playlist.id, song)) {
            onAdded(TextGuard.mask(playlist.name))
        } else {
            error = TextGuard.mask(app.playlists.lastError)
        }
    }

    fun unlockAndAdd() {
        val playlist = selected ?: return
        when {
            password.isBlank() -> error = "请输入歌单密码"
            !app.playlists.unlock(playlist.id, password) -> error = "密码不正确，请重试"
            else -> add(playlist)
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (selected != null) {
            Text("解锁「${TextGuard.mask(selected.name)}」后添加", color = c.text, fontSize = Typo.BODY.sp)
            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it.take(32)
                    error = ""
                },
                label = { Text("歌单密码") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { unlockAndAdd() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = c.text,
                    unfocusedTextColor = c.text,
                    focusedBorderColor = c.accent,
                    unfocusedBorderColor = c.line,
                    focusedLabelColor = c.accent,
                    unfocusedLabelColor = c.textDim,
                    cursorColor = c.accent,
                ),
                modifier = Modifier.fillMaxWidth().testTag("playlist-password-input"),
            )
            PlaylistChoice("解锁并添加", onClick = { unlockAndAdd() })
            PlaylistChoice("返回歌单列表", onClick = {
                pickerState.backToList()
            })
        } else {
            if (choices.isEmpty()) {
                Text("还没有自建歌单", color = c.textDim, fontSize = Typo.BODY.sp)
            }
            choices.forEach { playlist ->
                val locked = app.playlists.needsPassword(playlist.id) && !app.playlists.isUnlocked(playlist.id)
                val added = !locked && playlist.songs.any { it.identity == song.identity }
                val sameName = choices.filter { it.name == playlist.name }
                val ordinal = if (sameName.size > 1) "（${sameName.indexOf(playlist) + 1}/${sameName.size}）" else ""
                val label = TextGuard.mask(playlist.name) + ordinal
                val hint = when {
                    locked -> "私密 · 需要密码"
                    added -> "已添加"
                    playlist.isPrivate -> "${playlist.songs.size} 首 · 私密"
                    else -> "${playlist.songs.size} 首"
                }
                PlaylistChoice(
                    text = label,
                    hint = hint,
                    enabled = !added,
                    modifier = Modifier.testTag("playlist-choice-${playlist.id}"),
                    onClick = {
                        error = ""
                        if (locked) {
                            pickerState.selectedId = playlist.id
                            password = ""
                        } else {
                            add(playlist)
                        }
                    },
                )
            }
            PlaylistChoice("新建歌单并添加", onClick = onCreate)
            PlaylistChoice("返回", onClick = onBack)
        }
        if (error.isNotEmpty()) {
            Text(
                text = error,
                color = c.accentHi,
                fontSize = Typo.SUB.sp,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun PlaylistChoice(
    text: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = PullTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(pullShape(Dims.RADIUS_SMALL))
            .background(c.surfaceHi)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text, color = if (enabled) c.text else c.textDim, fontSize = Typo.BODY.sp)
        if (hint != null) Text(hint, color = c.textDim, fontSize = Typo.SUB.sp)
    }
}
