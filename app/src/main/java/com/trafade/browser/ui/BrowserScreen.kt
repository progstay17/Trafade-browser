package com.trafade.browser.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.trafade.browser.Screen
import com.trafade.browser.TrafadeState
import com.trafade.browser.data.ProfileEntity
import com.trafade.browser.data.SpaceEntity
import com.trafade.browser.pwa.ShortcutInstaller
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TrafadeRoot(state: TrafadeState) {
    com.trafade.browser.ui.TrafadeTheme {
        Surface(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxWidth()) {
                when (state.screen) {
                    Screen.BROWSER -> BrowserScreen(state)
                    Screen.SPACES -> SpacesScreen(state)
                    Screen.HISTORY -> HistoryScreen(state)
                }
            }
        }
        if (state.showProfileSheet) {
            ProfileSheet(state, onDismiss = { state.showProfileSheet = false })
        }
        NoticeBar(state)
    }
}

@Composable
private fun NoticeBar(state: TrafadeState) {
    val notice = state.notice ?: return
    LaunchedEffect(notice) {
        delay(2600)
        if (state.notice == notice) state.notice = null
    }
    Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.inverseSurface) {
            Text(
                text = notice,
                color = MaterialTheme.colorScheme.inverseOnSurface,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }
}

// ------------------------------------------------------------------- Browser

@Composable
private fun BrowserScreen(state: TrafadeState) {
    Scaffold(
        topBar = {
            Column {
                BrowserTopBar(state)
                AddressBar(state)
                if (state.progress < 1f) {
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth().height(2.dp)
                    )
                }
            }
        },
        bottomBar = { BrowserBottomBar(state) }
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            key(state.sessionKey) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context -> state.createWebView(context) },
                    onRelease = { view -> state.releaseWebView(view) }
                )
            }
        }
    }
}

@Composable
private fun BrowserTopBar(state: TrafadeState) {
    val profile = state.currentProfile
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.clickable { state.openProfileSheet() }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color(profile?.color ?: 0xFF0F766E.toInt()))
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = profile?.name ?: "Profil",
                    style = MaterialTheme.typography.labelLarge
                )
                Text(text = "  ▾", style = MaterialTheme.typography.labelLarge)
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = state.currentSpace?.name ?: state.pageTitle,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "Menu")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Install situs ini") },
                    onClick = {
                        menuOpen = false
                        state.installCurrentSite()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Situs tersimpan") },
                    onClick = {
                        menuOpen = false
                        state.openSpaces()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Riwayat") },
                    onClick = {
                        menuOpen = false
                        state.openHistory()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Ganti profil") },
                    onClick = {
                        menuOpen = false
                        state.openProfileSheet()
                    }
                )
            }
        }
    }
}

@Composable
private fun AddressBar(state: TrafadeState) {
    var text by remember { mutableStateOf(state.address) }
    LaunchedEffect(state.address) { text = state.address }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { state.goBack() }, enabled = state.canGoBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Kembali")
            }
            IconButton(onClick = { state.goForward() }, enabled = state.canGoForward) {
                Icon(Icons.Default.ArrowForward, contentDescription = "Maju")
            }
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go
                ),
                keyboardActions = KeyboardActions(onGo = { state.submit(text) }),
                modifier = Modifier.weight(1f).padding(vertical = 12.dp)
            )
            IconButton(onClick = { state.reload() }) {
                Icon(Icons.Default.Refresh, contentDescription = "Muat ulang")
            }
        }
    }
}

@Composable
private fun BrowserBottomBar(state: TrafadeState) {
    NavigationBar {
        NavigationBarItem(
            selected = state.screen == Screen.BROWSER,
            onClick = { state.openHome() },
            icon = { Icon(Icons.Default.Home, contentDescription = "Beranda") },
            label = { Text("Beranda") }
        )
        NavigationBarItem(
            selected = state.screen == Screen.SPACES,
            onClick = { state.openSpaces() },
            icon = { Icon(Icons.Default.List, contentDescription = "Situs") },
            label = { Text("Situs") }
        )
        NavigationBarItem(
            selected = state.screen == Screen.HISTORY,
            onClick = { state.openHistory() },
            icon = { Icon(Icons.Default.List, contentDescription = "Riwayat") },
            label = { Text("Riwayat") }
        )
        NavigationBarItem(
            selected = state.showProfileSheet,
            onClick = { state.openProfileSheet() },
            icon = { Icon(Icons.Default.Person, contentDescription = "Profil") },
            label = { Text("Profil") }
        )
    }
}

// -------------------------------------------------------------------- Profil

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileSheet(state: TrafadeState, onDismiss: () -> Unit) {
    var newName by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text("Profil", style = MaterialTheme.typography.titleLarge)
            Text(
                text = if (state.multiProfileSupported) {
                    "Tiap profil punya cookie, login, dan riwayat sendiri."
                } else {
                    "WebView di perangkat ini belum mendukung multi-profil, jadi semua profil berbagi sesi."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
            )
            state.profiles.forEach { profile ->
                ProfileRow(
                    profile = profile,
                    active = profile.id == state.currentProfile?.id,
                    onSelect = { state.switchProfile(profile) }
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f)
                )
                if (newName.isBlank()) {
                    Text(
                        "Nama profil baru",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TextButton(
                onClick = {
                    state.addProfile(newName)
                    newName = ""
                },
                enabled = newName.isNotBlank()
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Tambah profil")
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ProfileRow(profile: ProfileEntity, active: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(profile.color)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = profile.name.take(1).uppercase(),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(profile.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (active) Icon(Icons.Default.Check, contentDescription = "Aktif")
    }
}

// --------------------------------------------------------------------- Situs

@Composable
private fun SpacesScreen(state: TrafadeState) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ScreenHeader(title = "Situs tersimpan", onBack = { state.showBrowser() })
        if (state.spaces.isEmpty()) {
            EmptyHint("Belum ada situs. Buka situs lalu pilih \"Install situs ini\" dari menu.")
        } else {
            LazyColumn {
                items(state.spaces, key = { it.id }) { space ->
                    SpaceRow(
                        space = space,
                        onOpen = { state.openSpace(space) },
                        onDelete = { state.uninstallSpace(space) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SpaceRow(space: SpaceEntity, onOpen: () -> Unit, onDelete: () -> Unit) {
    val icon = remember(space.id, space.name) {
        ShortcutInstaller.monogram(space.name, space.themeColor ?: 0xFF0F766E.toInt())
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            bitmap = icon.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(space.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                space.origin,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Close, contentDescription = "Hapus")
        }
    }
}

// ------------------------------------------------------------------- Riwayat

@Composable
private fun HistoryScreen(state: TrafadeState) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ScreenHeader(
            title = "Riwayat",
            onBack = { state.showBrowser() },
            action = {
                TextButton(onClick = { state.clearHistory() }) { Text("Hapus") }
            }
        )
        if (state.history.isEmpty()) {
            EmptyHint("Belum ada riwayat untuk profil ini.")
        } else {
            LazyColumn {
                items(state.history, key = { it.id }) { entry ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { state.submit(entry.url) }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Text(
                            entry.title?.takeIf { it.isNotBlank() } ?: entry.url,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = entry.url + "  ·  " + formatTime(entry.visitedAt),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
        }
    }
}

// ------------------------------------------------------------------- Umum

@Composable
private fun ScreenHeader(title: String, onBack: () -> Unit, action: @Composable (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.Default.ArrowBack, contentDescription = "Kembali")
        }
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        action?.invoke()
    }
    HorizontalDivider()
}

@Composable
private fun EmptyHint(text: String) {
    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatTime(timestamp: Long): String =
    SimpleDateFormat("d MMM HH:mm", Locale("id", "ID")).format(Date(timestamp))
