package com.blood.browser

import android.app.DownloadManager
import android.content.*
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Environment
import android.view.WindowManager
import android.webkit.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlinx.coroutines.*
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private var awake by mutableStateOf(true)
    private var unlocked by mutableStateOf(false)
    private var lastPublic by mutableStateOf("")
    private var downloadUri: Uri? = null
    private val export = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { target ->
        val source=downloadUri
        if (target != null && source!=null) lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                requireNotNull(contentResolver.openInputStream(source)).use { input ->
                    requireNotNull(contentResolver.openOutputStream(target)).use { output -> input.copyTo(output) }
                }
            }.onFailure { withContext(Dispatchers.Main) { message("Export failed") } }
        }
    }
    private var web: WebView? = null
    private val prefs by lazy { getSharedPreferences("sites", MODE_PRIVATE) }
    private val config by lazy { File(filesDir,"config.toml") }
    private val database by lazy { File(filesDir,"tabs.sqlite").absolutePath }
    private val writer = Executors.newSingleThreadExecutor()
    private var panel by mutableStateOf("")
    private val downloads by lazy { getSystemService(DownloadManager::class.java) }
    private fun message(text: String) = Toast.makeText(this,text,Toast.LENGTH_SHORT).show()
    private fun guard(force:Boolean=false, action: () -> Unit) {
        if (!force && !prefs.getBoolean("lock",false)) { action(); return }
        BiometricPrompt.Builder(this).setTitle("Unlock Blood")
            .setNegativeButton("Cancel",mainExecutor) { _,_ -> }.build()
            .authenticate(CancellationSignal(),mainExecutor,object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = action()
                override fun onAuthenticationError(code: Int, error: CharSequence) = message(error.toString())
            })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if(prefs.getBoolean("lock",false)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            var initial by remember { mutableStateOf("") }
            LaunchedEffect(Unit) {
                initial = withContext(Dispatchers.IO) { Core.call(4,database).ifEmpty { Core.call(0) } }
            }
            if (prefs.getBoolean("lock",false) && !unlocked) {
                Box(Modifier.fillMaxSize().background(Color.Black),contentAlignment=Alignment.Center) {
                    Button({ guard { unlocked=true } }) { Text("Unlock tabs") }
                }
            } else if (initial.isNotEmpty()) Browser(lastPublic.ifEmpty { initial })
        }
    }

    override fun onStart() { super.onStart(); awake = true }
    override fun onStop() { awake = false; panel = ""; unlocked=false; super.onStop() }
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) awake = false
    }
    override fun onDestroy() { writer.shutdown(); super.onDestroy() }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun Browser(initial: String) {
        var session by remember { mutableStateOf(initial) }
        val obj = remember(session) { JSONObject(session) }
        val tabs = obj.getJSONArray("tabs")
        val index = obj.getInt("active")
        val tab = tabs.getJSONObject(index)
        val id = tab.getLong("id")
        val burn = tab.getBoolean("burner")
        val url = tab.getString("url")
        val host = Uri.parse(url).host.orEmpty()
        var theme by remember { mutableStateOf(if (config.exists()) config.readText() else defaults) }
        fun setting(key: String) = theme.lines().firstOrNull { it.substringBefore('=').trim()==key }
            ?.substringAfter('=')?.trim()?.trim('"').orEmpty()
        val light = setting("theme")=="paper"
        val bg = if (light) Color(0xfff7f7f5) else if (setting("theme")=="slate") Color(0xff20232b) else Color.Black
        val dock = if (light) Color.White else Color(0xff121215)
        val border = if (light) Color(0xffe2e2df) else Color(0xff222226)
        val ink = if (light) Color.Black else Color.White
        val accent = runCatching { Color(android.graphics.Color.parseColor(setting("accent"))) }.getOrDefault(Color(0xffff3b30))
        val shape = RoundedCornerShape((setting("radius").toIntOrNull() ?: 12).coerceIn(0,24).dp)
        val scale = (setting("scale").toIntOrNull() ?: 100).coerceIn(85,130)/100f
        var visible by remember(id) { mutableStateOf(true) }
        var count by remember(id) { mutableIntStateOf(0) }
        var progress by remember(id) { mutableFloatStateOf(0f) }
        var revision by remember { mutableIntStateOf(0) }
        var reader by remember(id) { mutableStateOf(burn) }
        var page by remember(id) { mutableStateOf<JSONObject?>(null) }
        var issue by remember(id,url) { mutableStateOf("") }
        var editing by remember { mutableStateOf("") }
        val shield = prefs.getBoolean("$host.shield",true)
        val scope = rememberCoroutineScope()
        fun change(cmd: String) {
            val next = Core.call(if(cmd=="burn") 3 else 2,session,cmd)
            if (next.isEmpty()) { message("Tab state unavailable"); return }
            if ((cmd=="burn" || cmd=="new") && next==session) { message("32 tab limit"); return }
            if (JSONObject(next).let { it.getJSONArray("tabs").getJSONObject(it.getInt("active")).getBoolean("burner") })
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if(cmd.startsWith("https://") && cmd!=url) page=null
            editing=""
            session = next
            panel = ""
            visible = true
            val publicState = Core.call(2,next,"persist")
            if (lastPublic != publicState && publicState.isNotEmpty()) {
                lastPublic=publicState
                writer.execute {
                    if (Core.call(4,database,publicState).isEmpty()) runOnUiThread { message("Tab save failed") }
                }
            }
        }
        LaunchedEffect(burn) {
            if (!burn && !prefs.getBoolean("lock",false)) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        fun go(value: String) {
            if (value=="about:preferences") { editing=theme; panel="Settings"; return }
            val dest = runCatching { Core.route(value) }.getOrNull()
            if (dest == null) { panel="HTTPS required"; return }
            change(dest)
            if (!reader) { revision++; count=0 }
        }
        fun back() {
            when {
                panel.isNotEmpty() -> panel=""
                reader && !burn -> reader=false
                web?.canGoBack()==true -> web?.goBack()
                tabs.length()>1 || burn -> change("close")
                else -> finish()
            }
        }
        fun action(key: String) {
            when(setting(key)) {
                "tabs" -> panel="Tabs"
                "history" -> panel="History"
                "new" -> change("new")
                "burner" -> change("burn")
                "previous" -> change(((index+tabs.length()-1)%tabs.length()).toString())
                "next" -> change(((index+1)%tabs.length()).toString())
                else -> panel="Menu"
            }
        }
        BackHandler { back() }
        LaunchedEffect(id,url,reader) {
            if (reader && url.isNotBlank() && page==null) {
                issue=""
                try { page=withContext(Dispatchers.IO) { Core.reader(url,burn) } }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { issue="Page unavailable in Reader" }
            }
        }
        @Composable fun item(label: String, click: () -> Unit) {
            Text(label,Modifier.fillMaxWidth().clickable(onClick=click).padding(14.dp),fontSize=16.sp)
        }
        @Composable fun controls() {
            if (!visible) return
            Column(Modifier.padding(horizontal=10.dp,vertical=6.dp).clip(shape).background(dock)
                .border(Dp.Hairline,border,shape)) {
                Box(Modifier.fillMaxWidth(progress).height(2.dp).background(accent))
                Row(Modifier.fillMaxWidth().height(50.dp),verticalAlignment=Alignment.CenterVertically) {
                    @Composable fun arrows() {
                        Text(" ‹ ",Modifier.combinedClickable(onClick={back()},onLongClick={action("hold")}),fontSize=32.sp)
                    }
                    @Composable fun tools() {
                        if (setting("layout")!="compact") Text("● $count", Modifier.clickable { panel="Shield" }.padding(8.dp),
                            color=if(shield) accent else ink,fontSize=11.sp,fontFamily=FontFamily.Monospace)
                        Text(tabs.length().toString(),Modifier.padding(3.dp).border(1.dp,ink,RoundedCornerShape(6.dp))
                            .pointerInput(session,theme) {
                                var x=0f; var y=0f
                                detectDragGestures(onDragStart={x=0f;y=0f},onDragEnd={
                                    if (y < -32.dp.toPx()) action("up")
                                    else if (kotlin.math.abs(x)>32.dp.toPx()) action(if(x<0)"left" else "right")
                                }) { c,d -> c.consume(); x+=d.x; y+=d.y }
                            }.clickable { panel="Tabs" }.padding(9.dp),fontSize=14.sp)
                        Text("•••",Modifier.clickable { panel="Menu" }.padding(10.dp))
                    }
                    val flip=setting("hand")=="left"
                    if (flip) tools() else arrows()
                    Text(host.ifEmpty { "Search or enter URL" }, Modifier.weight(1f).clip(shape).background(bg)
                        .clickable { editing=url; panel="Search" }.padding(10.dp), maxLines=1,fontSize=14.sp)
                    if (flip) arrows() else tools()
                }
            }
        }
        val density = LocalDensity.current
        CompositionLocalProvider(LocalContentColor provides ink, LocalDensity provides Density(density.density,density.fontScale*scale)) {
            Column(Modifier.fillMaxSize().background(bg).safeDrawingPadding().imePadding()) {
                if (visible) Text(if (url.isBlank()) "BLOOD" else "● HTTPS   $host" + if (burn) "  •  BURNER" else "",
                    Modifier.height(28.dp).align(Alignment.CenterHorizontally).padding(top=5.dp),
                    color=ink,fontSize=11.sp,fontFamily=FontFamily.Monospace,maxLines=1)
                if (setting("layout")=="top") controls()
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        url.isBlank() -> Column(Modifier.align(Alignment.Center).padding(30.dp)) {
                            Text(if(burn)"Burner" else "Blood",fontSize=46.sp,fontWeight=FontWeight.Black)
                            Text(if(burn)"Memory-only reader • Close to discard" else "A quieter web.",color=accent)
                            item("Search the web") { editing=""; panel="Search" }
                            item("Wikipedia") { go("en.wikipedia.org") }
                            item("Hacker News") { go("news.ycombinator.com") }
                        }
                        reader -> Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp)) {
                            Text(page?.optString("title") ?: issue.ifEmpty { "Reading…" },fontSize=26.sp)
                            SelectionContainer { Text(page?.optString("text").orEmpty(),fontSize=18.sp,lineHeight=28.sp) }
                            val links = page?.optJSONArray("links")
                            if (links!=null) for (i in 0 until links.length()) {
                                val link=links.getJSONObject(i)
                                item(link.getString("text").ifEmpty { link.getString("url") }) { go(link.getString("url")) }
                            }
                        }
                        awake -> key(id, revision) {
                            AndroidView(factory={ context ->
                                WebView(context).apply {
                                    web=this
                                    fun site(siteHost:String) {
                                        val scriptSupport=WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                                        settings.javaScriptEnabled=scriptSupport && prefs.getBoolean("$siteHost.js",true)
                                        settings.userAgentString=if (prefs.getBoolean("$siteHost.desktop",false))
                                            WebSettings.getDefaultUserAgent(context).replace("Mobile","").replace("Android","Linux")
                                            else WebSettings.getDefaultUserAgent(context)
                                    }
                                    site(host)
                                    settings.allowContentAccess=false
                                    settings.allowFileAccess=false
                                    settings.domStorageEnabled=true
                                    settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
                                    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
                                        WebViewCompat.addDocumentStartJavaScript(this,privacyScript,setOf("*"))
                                    setOnScrollChangeListener { _,_,y,_,old ->
                                        if (y<8 || y<old) visible=true else if (y-old>6) visible=false
                                    }
                                    webChromeClient=object: WebChromeClient() {
                                        override fun onProgressChanged(view: WebView, n: Int) {
                                            progress=if(n==100) 0f else n/100f
                                        }
                                    }
                                    webViewClient=object: WebViewClient() {
                                        @Volatile var origin=host
                                        override fun shouldOverrideUrlLoading(view:WebView, req:WebResourceRequest): Boolean {
                                            val clean=runCatching { Core.route(req.url.toString()) }.getOrNull()
                                            if(clean==null || req.url.scheme!="https") {
                                                if(req.isForMainFrame) panel="HTTPS required"
                                                return true
                                            }
                                            if (req.isForMainFrame) {
                                                site(req.url.host.orEmpty())
                                                if(clean!=req.url.toString()) { view.loadUrl(clean); return true }
                                            }
                                            return false
                                        }
                                        override fun shouldInterceptRequest(view:WebView, req:WebResourceRequest): WebResourceResponse? {
                                            val target=req.url.host.orEmpty()
                                            val deny=req.url.scheme!="https" || (prefs.getBoolean("${if(req.isForMainFrame)target else origin}.shield",true)
                                                && Core.blocked(target.toByteArray()))
                                            if (!deny) return null
                                            view.post { if (web===view) count++ }
                                            return WebResourceResponse("text/plain","UTF-8",403,"Blocked",emptyMap(),byteArrayOf().inputStream())
                                        }
                                        override fun doUpdateVisitedHistory(view:WebView, location:String, reload:Boolean) {
                                            if (view===web && location.startsWith("https://") && JSONObject(session).let { it.getJSONArray("tabs").getJSONObject(it.getInt("active")).getLong("id")==id }) {
                                                origin=Uri.parse(location).host.orEmpty()
                                                change(location)
                                            }
                                        }
                                        override fun onPageFinished(view:WebView, location:String) {
                                            if (web!==view || view.url!=location) return
                                            val h=Uri.parse(location).host.orEmpty()
                                            val css=prefs.getString("$h.css","").orEmpty() +
                                                if(prefs.getBoolean("$h.invert",false)) "html,img,video{filter:invert(1) hue-rotate(180deg)}" else ""
                                            if(css.isNotEmpty()) view.evaluateJavascript(
                                                "if(location.hostname===${JSONObject.quote(h)}){let s=document.createElement('style');s.textContent=${JSONObject.quote(css)};document.head.appendChild(s)}",null)
                                        }
                                    }
                                    setDownloadListener { target,_,_,_,_ -> editing=target; panel="Verify download" }
                                    loadUrl(url)
                                }
                            }, modifier=Modifier.fillMaxSize(),onReset=null,onRelease={ v ->
                                if(web===v) web=null
                                v.stopLoading(); v.destroy()
                            })
                        }
                    }
                    if (!visible) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(12.dp).clickable { visible=true })
                }
                if (setting("layout")!="top") controls()
            }
            if (panel.isNotEmpty()) key(panel) {
                Column(Modifier.fillMaxSize().background(bg).safeDrawingPadding().imePadding().padding(14.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(panel,Modifier.weight(1f),fontSize=22.sp)
                        Text("Close",Modifier.clickable { panel="" }.padding(12.dp),color=accent)
                    }
                    if (panel=="Tabs") {
                        Row { TextButton({ change("new") }) { Text("+ Tab",color=accent) }
                            TextButton({ change("burn") }) { Text(if(burn)"Close burner" else "+ Burner",color=accent) }
                            TextButton({ change("close") }) { Text("Close tab",color=accent) } }
                        LazyVerticalGrid(GridCells.Fixed(2)) {
                            items(tabs.length()) { i ->
                                val t=tabs.getJSONObject(i)
                                Text(if(t.getBoolean("burner")) "Burner" else Uri.parse(t.getString("url")).host ?: "New tab",
                                    Modifier.padding(5.dp).height(120.dp).background(dock,shape)
                                        .border(1.dp,if(i==index) accent else border,shape)
                                        .clickable { change(i.toString()) }.padding(14.dp),fontSize=14.sp)
                            }
                        }
                    } else Column(Modifier.verticalScroll(rememberScrollState())) {
                        when(panel) {
                            "Search","Settings","Site CSS","Verify download" -> {
                                val search=panel=="Search"
                                val focus=remember { FocusRequester() }
                                if (panel=="Verify download") Text("Enter the publisher’s SHA-256 digest")
                                var digest by remember { mutableStateOf("") }
                                BasicTextField(if(panel=="Verify download") digest else editing,
                                    { if(panel=="Verify download") digest=it else editing=it },
                                    Modifier.fillMaxWidth().focusRequester(focus).background(dock,shape).padding(14.dp),
                                    singleLine=search, textStyle=androidx.compose.ui.text.TextStyle(color=ink,fontSize=16.sp),
                                    cursorBrush=androidx.compose.ui.graphics.SolidColor(accent),
                                    keyboardOptions=KeyboardOptions(imeAction=if(search) ImeAction.Go else ImeAction.Default),
                                    keyboardActions=KeyboardActions(onGo={ go(editing) }))
                                LaunchedEffect(Unit) { focus.requestFocus() }
                                item(if(search)"Go" else "Apply") {
                                    when(panel) {
                                        "Search" -> go(editing)
                                        "Settings" -> { theme=editing; config.writeText(theme); panel="" }
                                        "Site CSS" -> { prefs.edit().putString("$host.css",editing).apply(); revision++; panel="" }
                                        else -> download(editing,digest)
                                    }
                                }
                                if(search) item("Clear    •    !g   !yt   !gh") { editing="" }
                                if(panel=="Settings") {
                                    Text("theme   oled / slate / paper\nlayout   floating / compact / top\nhand   left / right\nactions   next / previous / tabs / new / history / burner / menu")
                                    item("Biometric tab and bookmark lock • "+prefs.getBoolean("lock",false)) {
                                        val locked=prefs.getBoolean("lock",false)
                                        guard(true) { unlocked=true
                                            prefs.edit().putBoolean("lock",!locked).apply()
                                            if (locked) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                                            else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                                            panel="" }
                                    }
                                }
                            }
                            "History" -> web?.copyBackForwardList()?.let { list ->
                                for (i in list.currentIndex downTo 0) item(list.getItemAtIndex(i).url) {
                                    web?.goBackOrForward(i-list.currentIndex); panel=""
                                }
                            }
                            "HTTPS required" -> Text("This address was blocked. Use a valid HTTPS address.")
                            "Shield" -> {
                                if (!burn) for (k in listOf("shield","js","desktop","invert")) {
                                    val enabled=prefs.getBoolean("$host.$k",k=="shield"||k=="js")
                                    item("$k   •   "+if(enabled)"on" else "off") {
                                        prefs.edit().putBoolean("$host.$k",!enabled).apply(); revision++; panel=""
                                    }
                                }
                                if(!burn) item("Site CSS") { editing=prefs.getString("$host.css","").orEmpty(); panel="Site CSS" }
                                if(!burn) item("Toggle Reader") { reader=!reader; panel="" }
                            }
                            "Bookmarks" -> prefs.getStringSet("marks",emptySet())?.forEach { item(it) { go(it) } }
                            "Offline" -> filesDir.listFiles()?.filter { it.name.startsWith("article-") }?.forEach { f ->
                                val saved=JSONObject(f.readText())
                                item(saved.getString("address")) {
                                    reader=true; change(saved.getString("address"))
                                    page=saved
                                }
                            }
                            "Downloads" -> prefs.all.filterKeys { it.startsWith("download.") }.forEach { (k,v) ->
                                item("Verify #"+k.substringAfter('.')) { verify(k.substringAfter('.').toLong(),v.toString()) }
                            }
                            "Menu" -> {
                                item("New tab") { change("new") }
                                item(if(burn)"Close burner" else "Burner tab") { change("burn") }
                                item("Shield  •  $count blocked") { panel="Shield" }
                                if (!burn) {
                                    item("Bookmarks") { guard { panel="Bookmarks" } }
                                    item("Offline pages") { panel="Offline" }
                                    item("Downloads") { panel="Downloads" }
                                    if(url.isNotBlank()) {
                                        item("Bookmark this page") {
                                            prefs.edit().putStringSet("marks",prefs.getStringSet("marks",emptySet()).orEmpty()+url).apply()
                                            panel=""
                                        }
                                        item("Background play • direct media URL") {
                                            startForegroundService(Intent(this@MainActivity,Playback::class.java).setData(Uri.parse(url)))
                                            panel=""
                                        }
                                        if(reader && page!=null) item("Save offline") {
                                            File(filesDir,"article-$id-${System.currentTimeMillis()}").writeText(page!!.put("address",url).toString())
                                            panel=""
                                        }
                                        item("Share Markdown") {
                                            panel=""
                                            if(reader) share(page?.optString("markdown").orEmpty())
                                            else web?.evaluateJavascript("document.documentElement.outerHTML.slice(0,1000000)") { json ->
                                                val html=org.json.JSONTokener(json).nextValue().toString()
                                                scope.launch {
                                                    val result=withContext(Dispatchers.Default) { Core.html(html,url) }
                                                    share(result)
                                                }
                                            }
                                        }
                                    }
                                    item("Settings") { go("about:preferences") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun share(markdown: String) {
        if (markdown.isEmpty() || markdown.toByteArray().size > 160000) { message("Cannot share this selection"); return }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT,markdown),"Send Markdown"))
    }
    private fun download(target:String, hash:String) {
        if (!hash.matches(Regex("[a-fA-F0-9]{64}"))) { message("Expected 64 hex digits"); return }
        runCatching {
            val uri=Uri.parse(Core.checked(target))
            require(!Core.blocked(uri.host.orEmpty().toByteArray()))
            val req=DownloadManager.Request(uri).setDestinationInExternalFilesDir(this,Environment.DIRECTORY_DOWNLOADS,
                "pending-${System.currentTimeMillis()}.part")
            val id=downloads.enqueue(req)
            prefs.edit().putString("download.$id",hash.lowercase()).apply()
            panel="Downloads"
        }.onFailure { message("Download unavailable") }
    }
    private fun verify(id:Long, expected:String) {
        lifecycleScope.launch {
            val status=withContext(Dispatchers.IO) {
                runCatching {
                    val uri=downloads.getUriForDownloadedFile(id) ?: return@runCatching "Download incomplete"
                    val hash=MessageDigest.getInstance("SHA-256")
                    requireNotNull(contentResolver.openInputStream(uri)).use {
                        val buf=ByteArray(65536)
                        while(true) {
                            val n=it.read(buf)
                            if(n<0) break
                            hash.update(buf,0,n)
                        }
                    }
                    if(hash.digest().joinToString("") { "%02x".format(it) } == expected) "SHA-256 verified"
                    else { downloads.remove(id); "Digest mismatch • Deleted" }
                }.getOrDefault("Verification failed")
            }
            message(status)
            if (status=="SHA-256 verified") {
                downloadUri=downloads.getUriForDownloadedFile(id)
                export.launch("download-$id")
            }
        }
    }

    companion object {
        private const val defaults = """theme = "oled"
accent = "#FF3B30"
radius = 12
scale = 100
layout = "floating"
hand = "right"
left = "next"
right = "previous"
up = "tabs"
hold = "history"
"""
        private const val privacyScript = """
        (() => {
          for (const key of ['RTCPeerConnection','webkitRTCPeerConnection','RTCDataChannel'])
            try { Object.defineProperty(window,key,{value:undefined,configurable:false}); } catch (_) {}
          const raw = CanvasRenderingContext2D.prototype.getImageData;
          const seed = crypto.getRandomValues(new Uint8Array(1))[0];
          CanvasRenderingContext2D.prototype.getImageData = function(...a) {
            const image = raw.apply(this,a);
            for(let i=0;i<image.data.length && i<128;i+=4) image.data[i] ^= (seed >> ((i/4)%8)) & 1;
            return image;
          };
        })()
        """
    }
}
