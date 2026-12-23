package com.seuapp.music.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.seuapp.music.data.model.Playlist
import com.seuapp.music.data.model.Track
import com.seuapp.music.ui.theme.*
import com.seuapp.music.ui.viewmodel.MusicViewModel

/** Mimes que o seletor de arquivos aceita pro backup CSV do Spotify. */
private val CSV_MIME_TYPES = arrayOf(
    "text/*",
    "application/csv",
    "application/vnd.ms-excel",
    "application/octet-stream"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(viewModel: MusicViewModel, onTrackClick: (Track) -> Unit) {
    val playlists by viewModel.playlists.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val importProgress by viewModel.importProgress.collectAsState()
    val importMessage by viewModel.importMessage.collectAsState()
    var showSaveDialog by remember { mutableStateOf(false) }
    var showAddToDialog by remember { mutableStateOf<Track?>(null) }
    var newName by remember { mutableStateOf("") }
    var showLinkDialog by remember { mutableStateOf(false) }
    var linkUrl by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(0) }
    var selectedPlaylist by remember { mutableStateOf<Playlist?>(null) }

    val context = LocalContext.current
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            val displayName = runCatching {
                context.contentResolver
                    .query(it, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            }.getOrNull()
            viewModel.importSpotifyCsv(it, displayName)
        }
    }

    if (selectedPlaylist != null) {
        PlaylistDetailScreen(
            playlist = selectedPlaylist!!,
            viewModel = viewModel,
            onBack = { selectedPlaylist = null },
            onTrackClick = onTrackClick
        )
        return
    }

    Box(Modifier.fillMaxSize().background(DeepNavy)) {
        LazyColumn(contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Biblioteca", style = MaterialTheme.typography.headlineLarge, color = OffWhite)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(onClick = { csvLauncher.launch(CSV_MIME_TYPES) }, shape = CircleShape, color = NavyGlass) {
                            Icon(Icons.Default.FileUpload, "Importar CSV do Spotify", tint = ElectricCyan, modifier = Modifier.padding(8.dp).size(24.dp))
                        }
                        Surface(onClick = { showLinkDialog = true }, shape = CircleShape, color = NavyGlass) {
                            Icon(Icons.Default.Link, "Importar playlist por link", tint = ElectricCyan, modifier = Modifier.padding(8.dp).size(24.dp))
                        }
                        Surface(onClick = { showSaveDialog = true }, shape = CircleShape, color = ElectricCyan) {
                            Icon(Icons.Default.Add, "Nova Playlist", tint = OnCyanDark, modifier = Modifier.padding(8.dp).size(24.dp))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                TabRow(selectedTabIndex = tab, containerColor = Color.Transparent, contentColor = ElectricCyan) {
                    Tab(tab == 0, onClick = { tab = 0 }, text = { Text("Playlists", color = if (tab == 0) ElectricCyan else MutedSteel) })
                    Tab(tab == 1, onClick = { tab = 1 }, text = { Text("Favoritos", color = if (tab == 1) ElectricCyan else MutedSteel) })
                }
            }

            if (tab == 0) {
                if (playlists.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.LibraryMusic, null, tint = MutedSteel, modifier = Modifier.size(56.dp))
                                Spacer(Modifier.height(16.dp))
                                Text("Nenhuma playlist ainda.\nImporte o CSV do Spotify, um link do YouTube/Spotify/Deezer ou crie uma!", style = MaterialTheme.typography.bodyLarge, color = SteelText, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(16.dp))
                                Surface(
                                    onClick = { csvLauncher.launch(CSV_MIME_TYPES) },
                                    shape = RoundedCornerShape(50),
                                    color = NavyGlass,
                                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.4f))
                                ) {
                                    Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.FileUpload, null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Importar CSV do Spotify", color = ElectricCyan, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Surface(
                                    onClick = { showLinkDialog = true },
                                    shape = RoundedCornerShape(50),
                                    color = NavyGlass,
                                    border = BorderStroke(1.dp, NeonPurple.copy(alpha = 0.5f))
                                ) {
                                    Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Link, null, tint = NeonPurple, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Importar por link (YouTube, Spotify, Deezer)", color = NeonPurple, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(playlists) { playlist ->
                        PlaylistCard(playlist,
                            onClick = { selectedPlaylist = playlist },
                            onDelete = { viewModel.deletePlaylist(playlist.id) })
                    }
                }
            } else {
                if (favorites.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.FavoriteBorder, null, tint = MutedSteel, modifier = Modifier.size(56.dp))
                                Spacer(Modifier.height(16.dp))
                                Text("Toque no ♡ em qualquer música!", style = MaterialTheme.typography.bodyLarge, color = SteelText, textAlign = TextAlign.Center)
                            }
                        }
                    }
                } else {
                    items(favorites) { track ->
                        TrackCard(track, onClick = { viewModel.playQueue(favorites, track); onTrackClick(track) },
                            onFavorite = { viewModel.toggleFavorite(track) }, isFav = true,
                            onAddToPlaylist = { showAddToDialog = track })
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = SteelNavy, titleContentColor = OffWhite, textContentColor = SteelText,
            title = { Text("Nova Playlist") },
            text = {
                Column {
                    Text("Crie uma playlist vazia e adicione músicas depois.", style = MaterialTheme.typography.bodyMedium, color = SteelText)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = newName, onValueChange = { newName = it },
                        placeholder = { Text("Nome da playlist", color = MutedSteel) }, singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = MutedSteel,
                            focusedTextColor = OffWhite, unfocusedTextColor = OffWhite, cursorColor = ElectricCyan)
                    )
                }
            },
            confirmButton = { TextButton(onClick = { viewModel.savePlaylist(newName); newName = ""; showSaveDialog = false }) { Text("Criar", color = ElectricCyan) } },
            dismissButton = { TextButton(onClick = { showSaveDialog = false }) { Text("Cancelar", color = SteelText) } }
        )
    }

    if (showLinkDialog) {
        AlertDialog(
            onDismissRequest = { showLinkDialog = false },
            containerColor = SteelNavy, titleContentColor = OffWhite, textContentColor = SteelText,
            title = { Text("Importar por link") },
            text = {
                Column {
                    Text(
                        "Cole um link de playlist, álbum ou faixa do YouTube/YouTube Music, Spotify ou Deezer.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SteelText
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = linkUrl, onValueChange = { linkUrl = it },
                        placeholder = { Text("https://... (YouTube, Spotify ou Deezer)", color = MutedSteel) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = MutedSteel,
                            focusedTextColor = OffWhite, unfocusedTextColor = OffWhite, cursorColor = ElectricCyan)
                    )
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        viewModel.importLink(linkUrl, playNow = true)
                        linkUrl = ""
                        showLinkDialog = false
                    }) { Text("Tocar Playlist", color = ElectricCyan) }
                    TextButton(onClick = {
                        viewModel.importLink(linkUrl)
                        linkUrl = ""
                        showLinkDialog = false
                    }) { Text("Importar", color = ElectricCyan) }
                }
            },
            dismissButton = { TextButton(onClick = { showLinkDialog = false }) { Text("Cancelar", color = SteelText) } }
        )
    }

    showAddToDialog?.let { trk ->
        AlertDialog(
            onDismissRequest = { showAddToDialog = null },
            containerColor = SteelNavy, titleContentColor = OffWhite, textContentColor = SteelText,
            title = { Text("Adicionar à playlist", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    Text(trk.title, style = MaterialTheme.typography.bodyMedium, color = ElectricCyan)
                    Spacer(Modifier.height(12.dp))
                    if (playlists.isEmpty()) {
                        Text("Nenhuma playlist criada ainda.", style = MaterialTheme.typography.bodyMedium, color = SteelText)
                    } else {
                        playlists.forEach { p ->
                            Surface(onClick = {
                                viewModel.addTrackToPlaylist(p.id, trk)
                                showAddToDialog = null
                            }, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
                                Text(p.name, modifier = Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = OffWhite)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showAddToDialog = null }) { Text("Cancelar", color = SteelText) } }
        )
    }

    importProgress?.let { p ->
        AlertDialog(
            onDismissRequest = {},
            containerColor = SteelNavy, titleContentColor = OffWhite, textContentColor = SteelText,
            title = { Text("Importando do ${p.source}") },
            text = {
                Column {
                    Text(
                        if (p.total > 0) "Buscando ${p.current}/${p.total} — ${p.songTitle}" else p.songTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = OffWhite,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(14.dp))
                    LinearProgressIndicator(
                        progress = { if (p.total > 0) p.current.toFloat() / p.total else 0f },
                        color = ElectricCyan,
                        trackColor = NavyGlass,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("${p.found} encontradas", style = MaterialTheme.typography.labelSmall, color = MutedSteel)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { viewModel.cancelImport() }) { Text("Cancelar", color = SteelText) } }
        )
    }

    importMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { viewModel.clearImportMessage() },
            containerColor = SteelNavy, titleContentColor = OffWhite, textContentColor = SteelText,
            title = { Text("Importar playlist") },
            text = { Text(msg, style = MaterialTheme.typography.bodyMedium, color = SteelText) },
            confirmButton = { TextButton(onClick = { viewModel.clearImportMessage() }) { Text("OK", color = ElectricCyan) } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistDetailScreen(
    playlist: Playlist,
    viewModel: MusicViewModel,
    onBack: () -> Unit,
    onTrackClick: (Track) -> Unit
) {
    Box(Modifier.fillMaxSize().background(DeepNavy)) {
        LazyColumn(contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(onClick = onBack, shape = CircleShape, color = NavyGlass.copy(alpha = 0.6f)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", modifier = Modifier.padding(8.dp).size(24.dp), tint = OffWhite)
                    }
                    Text(playlist.name, style = MaterialTheme.typography.titleLarge, color = OffWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Surface(shape = CircleShape, color = NavyGlass.copy(alpha = 0.6f)) {
                        Icon(Icons.Default.MoreVert, "Mais", modifier = Modifier.padding(8.dp).size(24.dp), tint = OffWhite)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text("${playlist.tracks.size} músicas", style = MaterialTheme.typography.bodyMedium, color = SteelText)
                Spacer(Modifier.height(8.dp))

                if (playlist.tracks.isNotEmpty()) {
                    Surface(
                        onClick = { viewModel.loadPlaylistTracks(playlist); onTrackClick(playlist.tracks.first()) },
                        shape = RoundedCornerShape(50),
                        color = ElectricCyan,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.PlayArrow, null, tint = OnCyanDark, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Tocar Playlist", style = MaterialTheme.typography.titleMedium, color = OnCyanDark)
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
            }

            if (playlist.tracks.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.QueueMusic, null, tint = MutedSteel, modifier = Modifier.size(64.dp))
                            Spacer(Modifier.height(16.dp))
                            Text("Playlist vazia", style = MaterialTheme.typography.titleMedium, color = SteelText)
                            Spacer(Modifier.height(8.dp))
                            Text("Adicione músicas pela tela de busca ou favoritos", style = MaterialTheme.typography.bodyMedium, color = MutedSteel, textAlign = TextAlign.Center)
                        }
                    }
                }
            } else {
                items(playlist.tracks) { track ->
                    PlaylistTrackCard(track = track,
                        onClick = { viewModel.playQueue(playlist.tracks, track); onTrackClick(track) },
                        onRemove = { viewModel.removeTrackFromPlaylist(playlist.id, track) })
                }
            }
        }
    }
}

@Composable
private fun PlaylistCard(playlist: Playlist, onClick: () -> Unit, onDelete: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = NavyGlass, tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(12.dp), color = NeonPurple.copy(alpha = 0.2f), modifier = Modifier.size(52.dp)) {
                Icon(Icons.Default.QueueMusic, null, tint = ElectricCyan, modifier = Modifier.padding(12.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(playlist.name, style = MaterialTheme.typography.titleMedium, color = OffWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${playlist.tracks.size} músicas", style = MaterialTheme.typography.bodyMedium, color = SteelText)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, "Excluir", tint = ErrorRed, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun PlaylistTrackCard(track: Track, onClick: () -> Unit, onRemove: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(12.dp), color = NavyGlass.copy(alpha = 0.6f), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(model = track.thumbnail, contentDescription = null, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.bodyMedium, color = OffWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.channel, style = MaterialTheme.typography.labelSmall, color = SteelText, maxLines = 1)
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Default.RemoveCircleOutline, "Remover", tint = ErrorRed, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun TrackCard(track: Track, onClick: () -> Unit, onFavorite: () -> Unit, isFav: Boolean, onAddToPlaylist: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(12.dp), color = NavyGlass.copy(alpha = 0.6f), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(model = track.thumbnail, contentDescription = null, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.bodyMedium, color = OffWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.channel, style = MaterialTheme.typography.labelSmall, color = SteelText, maxLines = 1)
            }
            IconButton(onClick = onAddToPlaylist) {
                Icon(Icons.Default.PlaylistAdd, "Adicionar à playlist", tint = MutedSteel, modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onFavorite) {
                Icon(if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Favorito",
                    tint = if (isFav) SoftCoral else MutedSteel, modifier = Modifier.size(20.dp))
            }
        }
    }
}
