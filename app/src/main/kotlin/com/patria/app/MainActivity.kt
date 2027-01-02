package com.patria.app

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch

private val PatriaBg = Color(0xFF0F0F0F)
private val PatriaSurface = Color(0xFF181818)
private val PatriaElevated = Color(0xFF222222)
private val PatriaText = Color(0xFFF2F2F2)
private val PatriaMuted = Color(0xFF9E9E9E)
private val PatriaAccent = Color(0xFFFF3B5C)

private val DarkPalette = darkColorScheme(
    primary = PatriaAccent,
    onPrimary = Color.White,
    background = PatriaBg,
    onBackground = PatriaText,
    surface = PatriaSurface,
    onSurface = PatriaText,
    surfaceVariant = PatriaElevated,
    onSurfaceVariant = PatriaMuted
)

private fun Long.compact(): String = when {
    this >= 1_000_000 -> String.format("%.1fM", this / 1_000_000.0)
    this >= 1_000 -> String.format("%.1fK", this / 1_000.0)
    else -> toString()
}

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = DarkPalette) {
                val nav = rememberNavController()
                val backStack by nav.currentBackStackEntryAsState()
                val route = backStack?.destination?.route ?: "home"
                val snack = remember { SnackbarHostState() }
                val scope = rememberCoroutineScope()
                val toast: (String) -> Unit = { msg -> scope.launch { snack.showSnackbar(msg) } }
                var selectedPost by remember { mutableStateOf<PostItem?>(null) }

                val tabs = listOf(
                    Triple("home", "Home", Icons.Default.Home),
                    Triple("shorts", "Shorts", Icons.Default.PlayArrow),
                    Triple("create", "Create", Icons.Default.AddCircle),
                    Triple("inbox", "Inbox", Icons.Default.Forum),
                    Triple("library", "Library", Icons.Default.LibraryBooks)
                )

                Scaffold(
                    snackbarHost = { SnackbarHost(snack) },
                    topBar = {
                        if (route != "auth" && route != "watch") {
                            TopAppBar(
                                title = { Text("Patria", fontWeight = FontWeight.ExtraBold, color = PatriaAccent) },
                                actions = {
                                    IconButton(onClick = { nav.navigate("search") }) { Icon(Icons.Default.Search, "Search") }
                                    IconButton(onClick = { nav.navigate("settings") }) { Icon(Icons.Default.Settings, "Settings") }
                                }
                            )
                        }
                    },
                    bottomBar = {
                        if (route != "auth") {
                            NavigationBar {
                                tabs.forEach { (r, label, icon) ->
                                    NavigationBarItem(
                                        selected = route == r,
                                        onClick = { nav.navigate(r) { launchSingleTop = true } },
                                        icon = { Icon(icon, label) },
                                        label = { Text(label) }
                                    )
                                }
                            }
                        }
                    }
                ) { padding ->
                    NavHost(navController = nav, startDestination = "home", modifier = Modifier.padding(padding)) {
                        composable("auth") { AuthScreen(onDone = { nav.navigate("home") { popUpTo("auth") { inclusive = true } } }, onToast = toast) }
                        composable("home") { HomeScreen(onOpen = { selectedPost = it; nav.navigate("watch") }, onCreate = { nav.navigate("create") }) }
                        composable("watch") { selectedPost?.let { WatchScreen(it, onBack = { nav.popBackStack() }, onToast = toast) } }
                        composable("shorts") { ShortsScreen() }
                        composable("search") { SearchScreen(onOpen = { selectedPost = it; nav.navigate("watch") }, onToast = toast) }
                        composable("create") { CreateScreen(onToast = toast) }
                        composable("inbox") { InboxScreen(onToast = toast) }
                        composable("library") { LibraryScreen(onSettings = { nav.navigate("settings") }) }
                        composable("settings") { SettingsScreen(onAuth = { nav.navigate("auth") }) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthScreen(onDone: () -> Unit, onToast: (String) -> Unit) {
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var signUp by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().background(PatriaBg).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (signUp) "Create Patria Account" else "Sign in to Patria", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (!ApiConfig.isSupabaseConfigured) {
            Text("Add SUPABASE_URL & SUPABASE_ANON_KEY in PatriaBackend.kt for live auth.", color = PatriaAccent, style = MaterialTheme.typography.bodySmall)
        }
        OutlinedTextField(email, { email = it }, label = { Text("Email") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        Button(enabled = !busy && email.isNotBlank() && pass.length >= 6, modifier = Modifier.fillMaxWidth(), onClick = {
            busy = true
            scope.launch {
                val res = runCatching { if (signUp) SupabaseClient.signUpWithEmail(email.trim(), pass) else SupabaseClient.signInWithEmail(email.trim(), pass) }
                busy = false
                res.onSuccess { onToast("Signed in: ${it.email}"); onDone() }.onFailure { onToast(it.message ?: "Auth failed") }
            }
        }) { Text(if (busy) "Working..." else if (signUp) "Register" else "Sign In") }
        TextButton(onClick = { signUp = !signUp }) { Text(if (signUp) "Have an account? Sign in" else "New here? Register") }
        OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Continue as Guest") }
    }
}

@Composable
private fun HomeScreen(onOpen: (PostItem) -> Unit, onCreate: () -> Unit) {
    val chips = listOf("all", "video", "short", "audio", "image", "text")
    var selected by remember { mutableStateOf("all") }
    var posts by remember { mutableStateOf<List<PostItem>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(selected) {
        loading = true; error = null
        PatriaRepository.getPosts(typeFilter = selected.takeIf { it != "all" })
            .onSuccess { posts = it }
            .onFailure { error = it.message }
        loading = false
    }

    LazyColumn(Modifier.fillMaxSize().background(PatriaBg), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(chips) { c -> FilterChip(selected = selected == c, onClick = { selected = c }, label = { Text(c.replaceFirstChar { it.uppercase() }) }) }
            }
        }
        when {
            loading -> item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            error != null -> item {
                Surface(color = PatriaSurface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Supabase Not Connected", fontWeight = FontWeight.Bold, color = PatriaAccent)
                        Text(error ?: "", style = MaterialTheme.typography.bodySmall, color = PatriaMuted)
                    }
                }
            }
            posts.isEmpty() -> item {
                Surface(color = PatriaSurface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("No posts in Supabase yet", fontWeight = FontWeight.SemiBold)
                        Button(onClick = onCreate) { Text("Create First Post") }
                    }
                }
            }
            else -> items(posts) { p ->
                Surface(color = PatriaSurface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().clickable { onOpen(p) }) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(p.type.name, color = PatriaAccent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Text(p.title, fontWeight = FontWeight.Bold)
                        Text("${p.category} · ${p.views.compact()} views · ${p.likes.compact()} likes", style = MaterialTheme.typography.bodySmall, color = PatriaMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchScreen(post: PostItem, onBack: () -> Unit, onToast: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var comments by remember { mutableStateOf<List<CommentItem>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    val url = remember(post.mediaUrl) { if (post.mediaUrl.isNotBlank()) TelegramStorageAdapter.getStreamUrl(post.mediaUrl) else "" }
    val player = remember(url) {
        if (url.isNotBlank()) ExoPlayer.Builder(ctx).build().apply { setMediaItem(MediaItem.fromUri(Uri.parse(url))); prepare() } else null
    }
    DisposableEffect(player) { onDispose { player?.release() } }
    LaunchedEffect(post.id) { PatriaRepository.getComments(post.id).onSuccess { comments = it } }

    LazyColumn(Modifier.fillMaxSize().background(PatriaBg), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            if (player != null) {
                AndroidView(factory = { PlayerView(it).apply { this.player = player } }, modifier = Modifier.fillMaxWidth().height(220.dp))
            } else {
                Surface(color = PatriaElevated, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().height(140.dp)) {
                    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) { Text("No media URL attached", color = PatriaMuted) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(post.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(post.description, style = MaterialTheme.typography.bodySmall, color = PatriaMuted)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(draft, { draft = it }, label = { Text("Add comment") }, modifier = Modifier.weight(1f))
                Button(onClick = {
                    val t = draft.trim()
                    if (t.isBlank()) return@Button
                    scope.launch {
                        val author = SupabaseClient.currentSession?.email ?: "Guest"
                        PatriaRepository.postComment(post.id, author, t)
                            .onSuccess { comments = listOf(it) + comments; draft = "" }
                            .onFailure { onToast(it.message ?: "Failed") }
                    }
                }) { Text("Post") }
            }
        }
        items(comments) { c ->
            Surface(color = PatriaSurface, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp)) { Text(c.authorName, fontWeight = FontWeight.SemiBold); Text(c.body, color = PatriaMuted, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun ShortsScreen() {
    var shorts by remember { mutableStateOf<List<PostItem>>(emptyList()) }
    var status by remember { mutableStateOf("Loading shorts...") }
    LaunchedEffect(Unit) {
        PatriaRepository.getPosts(typeFilter = "short")
            .onSuccess { shorts = it; status = if (it.isEmpty()) "No shorts yet." else "" }
            .onFailure { status = it.message ?: "Connect Supabase." }
    }
    if (shorts.isEmpty()) {
        Box(Modifier.fillMaxSize().background(PatriaBg).padding(24.dp), contentAlignment = Alignment.Center) { Text(status, color = PatriaMuted) }
        return
    }
    val pager = rememberPagerState(pageCount = { shorts.size })
    VerticalPager(state = pager, modifier = Modifier.fillMaxSize().background(PatriaBg)) { idx ->
        val s = shorts[idx]
        Box(Modifier.fillMaxSize().padding(20.dp)) {
            Column(Modifier.align(Alignment.BottomStart)) { Text(s.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold); Text(s.description, color = PatriaMuted) }
        }
    }
}

@Composable
private fun SearchScreen(onOpen: (PostItem) -> Unit, onToast: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<PostItem>>(emptyList()) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(PatriaBg).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(q, { q = it }, label = { Text("Search posts") }, modifier = Modifier.weight(1f))
            Button(onClick = { scope.launch { PatriaRepository.getPosts(query = q.trim()).onSuccess { results = it }.onFailure { onToast(it.message ?: "Error") } } }) { Text("Go") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results) { p ->
                Surface(color = PatriaSurface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().clickable { onOpen(p) }) {
                    Column(Modifier.padding(12.dp)) { Text(p.title, fontWeight = FontWeight.Bold); Text(p.type.name, color = PatriaMuted, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}

@Composable
private fun CreateScreen(onToast: (String) -> Unit) {
    var title by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var media by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(PostType.VIDEO) }
    var vis by remember { mutableStateOf(Visibility.PUBLIC) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().background(PatriaBg).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Publish Post", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        OutlinedTextField(title, { title = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(desc, { desc = it }, label = { Text("Description") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(media, { media = it }, label = { Text("Stream URL or Telegram fileId") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(PostType.VIDEO, PostType.SHORT, PostType.AUDIO, PostType.TEXT).forEach { t -> FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.name) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Visibility.entries.forEach { v -> FilterChip(selected = vis == v, onClick = { vis = v }, label = { Text(v.name) }) }
        }
        Button(enabled = !busy && title.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
            busy = true
            scope.launch {
                val author = SupabaseClient.currentSession?.userId ?: "guest"
                PatriaRepository.publishPost(PostItem("", author, type, title.trim(), desc.trim(), "Education", emptyList(), vis, 0, 0, mediaUrl = media.trim()))
                    .onSuccess { onToast("Published: ${it.id}"); title = ""; desc = ""; media = "" }
                    .onFailure { onToast(it.message ?: "Failed") }
                busy = false
            }
        }) { Text(if (busy) "Publishing..." else "Publish") }
    }
}

@Composable
private fun InboxScreen(onToast: (String) -> Unit) {
    var msgs by remember { mutableStateOf<List<MessageItem>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { PatriaRepository.getMessages().onSuccess { msgs = it }.onFailure { err = it.message } }

    Column(Modifier.fillMaxSize().background(PatriaBg).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Inbox", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (err != null) Text(err ?: "", color = PatriaAccent, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(draft, { draft = it }, label = { Text("Message") }, modifier = Modifier.weight(1f))
            Button(onClick = {
                if (draft.isBlank()) return@Button
                scope.launch {
                    val sender = SupabaseClient.currentSession?.email ?: "Guest"
                    PatriaRepository.sendMessage(sender, draft.trim()).onSuccess { msgs = listOf(it) + msgs; draft = ""; err = null }.onFailure { onToast(it.message ?: "Failed") }
                }
            }) { Text("Send") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(msgs) { m -> Surface(color = PatriaSurface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) { Text(m.senderName, fontWeight = FontWeight.SemiBold); Text(m.body, color = PatriaMuted) } } }
        }
    }
}

@Composable
private fun LibraryScreen(onSettings: () -> Unit) {
    var lists by remember { mutableStateOf<List<PlaylistItem>>(emptyList()) }
    LaunchedEffect(Unit) { PatriaRepository.getPlaylists(SupabaseClient.currentSession?.userId ?: "guest").onSuccess { lists = it } }
    LazyColumn(Modifier.fillMaxSize().background(PatriaBg), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Library", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        items(lists) { pl -> Surface(color = PatriaSurface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { Text(pl.title, fontWeight = FontWeight.SemiBold); Text("${pl.postIds.size} items", color = PatriaMuted, style = MaterialTheme.typography.labelSmall) } } }
        item { Button(onClick = onSettings, modifier = Modifier.fillMaxWidth()) { Text("Settings & Not Started Backlog") } }
    }
}

@Composable
private fun SettingsScreen(onAuth: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().background(PatriaBg), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Settings & Status", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Surface(color = PatriaSurface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Supabase Connected: ${if (ApiConfig.isSupabaseConfigured) "YES" else "NO"}", color = PatriaAccent, fontWeight = FontWeight.SemiBold)
                    Text("Account: ${SupabaseClient.currentSession?.email ?: "Guest"}", color = PatriaMuted, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { SupabaseClient.currentSession = null; onAuth() }) { Text("Sign In / Switch") }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Not Started Features", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        items(NotStartedBacklog.items) { b ->
            Surface(color = PatriaSurface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) { Text("${b.code} · ${b.title}", fontWeight = FontWeight.SemiBold); Text(b.status, color = PatriaMuted, style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}
