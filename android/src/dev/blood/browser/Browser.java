package dev.blood.browser;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.webkit.*;
import android.widget.*;
import org.json.*;
import java.io.IOException;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.*;
import static android.view.ViewGroup.LayoutParams.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class Browser extends Activity {
    private static final int PAPER = 0xfffffaf5, INK = 0xff231d22, RED = 0xffb41938,
            DIM = 0xff675d5c, TINT = 0xfff5e8e3, WHITE = 0xffffffff;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            r -> new Thread(null, r, "blood-reader", 8 * 1024 * 1024));
    private final Deque<String> history = new ArrayDeque<>();
    private Future<?> task;
    private int generation;
    private Archive archive;
    private EditText address;
    private FrameLayout content;
    private LinearLayout body, nav;
    private WebView live;
    private JSONObject page;
    private String url = "";
    private boolean offline;
    private enum Screen { HOME, LOADING, READER, LINKS, CHANGES, SAVED, LIVE, ERROR }
    private Screen screen;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        archive = new Archive(this);
        LinearLayout root = box(false);
        root.setBackgroundColor(PAPER);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR |
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR | View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        getWindow().setStatusBarColor(PAPER);
        getWindow().setNavigationBarColor(PAPER);
        LinearLayout bar = box(true);
        bar.setPadding(dp(10), dp(10), dp(10), dp(8));
        address = new EditText(this);
        address.setSingleLine();
        address.setSelectAllOnFocus(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        address.setHint("Search or enter an address");
        address.setHintTextColor(DIM);
        address.setTextColor(INK);
        address.setTextSize(16);
        address.setBackground(round(TINT));
        address.setPadding(dp(14), 0, dp(8), 0);
        address.setOnEditorActionListener((v, id, key) -> { go(); return true; });
        bar.addView(address, new LinearLayout.LayoutParams(0, dp(50), 1));
        bar.addView(button("Go", RED, WHITE, this::go));
        root.addView(bar);
        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        nav = box(true);
        nav.setPadding(dp(4), dp(4), dp(4), dp(4));
        action(nav, "Home", this::home);
        action(nav, "Reader", () -> {
            if (screen == Screen.LIVE && !url.isEmpty()) open(url);
            else if (page != null) article();
            else go();
        });
        action(nav, "Live", () -> {
            if (screen == Screen.LIVE) live.reload();
            else try { browse(Reader.address(address.getText().toString())); }
            catch (IOException e) { toast(e.getMessage()); }
        });
        action(nav, "Saved", this::library);
        root.addView(nav);
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        setContentView(root);
        home();
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private LinearLayout box(boolean horizontal) {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        return view;
    }
    private GradientDrawable round(int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(16));
        return bg;
    }
    private Button button(String name, int bg, int fg, Runnable run) {
        Button b = new Button(this);
        b.setText(name);
        b.setTextColor(fg);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinWidth(0);
        b.setMinimumWidth(dp(52));
        b.setMinimumHeight(dp(50));
        b.setPadding(dp(6), dp(6), dp(6), dp(6));
        b.setBackground(round(bg));
        b.setOnClickListener(v -> run.run());
        return b;
    }
    private void action(LinearLayout bar, String label, Runnable run) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
        params.setMargins(dp(2), dp(2), dp(2), dp(2));
        bar.addView(button(label, bar.getParent() == body ? TINT : PAPER, RED, run), params);
    }
    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(size);
        t.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setPadding(0, dp(8), 0, dp(8));
        t.setLineSpacing(dp(3), 1);
        body.addView(t);
        return t;
    }
    private void label(String s) { text(s, 13, RED, true).setLetterSpacing(0.08f); }
    private void title(String s) { text(s, 30, INK, true).setTypeface(Typeface.SERIF, Typeface.BOLD); }
    private void row(String name, String details, Runnable run) {
        LinearLayout item = box(false);
        item.setPadding(dp(14), dp(10), dp(14), dp(10));
        item.setBackground(round(WHITE));
        TextView a = new TextView(this);
        a.setText(name);
        a.setTextSize(17);
        a.setMaxLines(3);
        a.setTextColor(INK);
        a.setTypeface(Typeface.DEFAULT_BOLD);
        item.addView(a);
        TextView b = new TextView(this);
        b.setText(details);
        b.setTextSize(14);
        b.setMaxLines(3);
        b.setTextColor(DIM);
        item.addView(b);
        item.setOnClickListener(v -> run.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        p.bottomMargin = dp(8);
        body.addView(item, p);
    }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
    private void show(Screen next) {
        generation++;
        if (task != null) task.cancel(true);
        screen = next;
        int current = next == Screen.HOME ? 0 : next == Screen.LIVE ? 2 : next == Screen.SAVED ? 3 : 1;
        for (int i = 0; i < nav.getChildCount(); i++) {
            Button item = (Button)nav.getChildAt(i);
            item.setSelected(i == current);
            item.setBackground(round(i == current ? RED : PAPER));
            item.setTextColor(i == current ? WHITE : DIM);
        }
        address.clearFocus();
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(address.getWindowToken(), 0);
        content.removeAllViews();
        if (live != null) {
            WebView old = live;
            live = null;
            old.stopLoading();
            old.destroy();
        }
        ScrollView scroll = new ScrollView(this);
        body = box(false);
        body.setPadding(dp(20), dp(12), dp(20), dp(32));
        scroll.addView(body);
        content.addView(scroll);
        address.setText(url);
    }

    private void home() {
        url = "";
        page = null;
        history.clear();
        show(Screen.HOME);
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        body.addView(icon, dp(58), dp(58));
        title("Blood Browser");
        text("Read without scripts, images or ads loaded from other sites. Tap Live for interactive pages.", 17, DIM, false);
        label("START READING");
        row("Wikipedia", "Explore the free encyclopedia", () -> open("https://en.wikipedia.org/wiki/Main_Page"));
        row("Hacker News", "Technology and discussion", () -> open("https://news.ycombinator.com/"));
        row("Your snapshots", "Read offline or check what changed", this::library);
        text("Searches go to DuckDuckGo. Only HTTPS pages open here.", 14, DIM, false);
    }

    private void go() {
        try {
            String target = Reader.address(address.getText().toString());
            if (screen == Screen.LIVE) {
                live.loadUrl(target);
                address.clearFocus();
                getSystemService(InputMethodManager.class).hideSoftInputFromWindow(address.getWindowToken(), 0);
            }
            else open(target);
        } catch (IOException e) { toast(e.getMessage()); }
    }
    private void open(String target) {
        try { Reader.secure(target); }
        catch (IOException e) { toast(e.getMessage()); return; }
        if (page != null && !offline && !url.equals(target)) {
            history.push(url);
            if (history.size() > 80) history.removeLast();
        }
        url = target;
        page = null;
        show(Screen.LOADING);
        label("BLOOD  /  READER");
        title("Opening page…");
        body.addView(new ProgressBar(this));
        int token = generation;
        task = worker.submit(() -> {
            try {
                Reader.Result result = Reader.fetch(target);
                JSONObject data = new JSONObject(result.json);
                runOnUiThread(() -> {
                    if (generation != token) return;
                    url = result.url;
                    page = data;
                    offline = false;
                    article();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (generation != token) return;
                    show(Screen.ERROR);
                    title("Couldn’t read this page");
                    text(e.getMessage(), 16, DIM, false);
                    row("Retry", "Fetch the page again", () -> open(target));
                    row("Open in Live", "Allow JavaScript and site resources", () -> browse(target));
                });
            }
        });
    }

    private String heading() {
        String name = page.optString("title").trim();
        return name.isEmpty() ? android.net.Uri.parse(url).getHost() : name;
    }
    private void article() {
        show(Screen.READER);
        label(offline ? "SAVED  /  OFFLINE" : "BLOOD  /  READER");
        title(heading());
        LinearLayout bar = box(true);
        body.addView(bar);
        action(bar, "Links " + page.optJSONArray("links").length(), this::links);
        action(bar, offline ? "Check" : "Save", offline ? () -> open(url) : this::save);
        action(bar, "More", this::more);
        if (!offline && archive.load(url) != null)
            row("What changed?", "Compare with your saved copy", this::compare);
        if (page.optBoolean("truncated")) text("Some content or links were omitted for size.", 14, RED, false);
        String article = page.optString("text");
        if (article.trim().isEmpty()) {
            row("Open in Live", "No readable text. This site may need JavaScript.", () -> browse(url));
        } else {
            TextView t = text(article, 19, INK, false);
            t.setTextIsSelectable(true);
            t.setTypeface(Typeface.SERIF);
            t.setLineSpacing(dp(6), 1);
        }
    }

    private void links() {
        show(Screen.LINKS);
        JSONArray list = page.optJSONArray("links");
        label("LINK INDEX");
        title(list.length() + " HTTPS links");
        for (boolean internal : new boolean[]{true, false}) {
            boolean first = true;
            for (int i = 0; i < list.length(); i++) {
                JSONObject link = list.optJSONObject(i);
                if (link.optBoolean("internal") != internal) continue;
                if (first) { label(internal ? "SAME HOST" : "OTHER HOSTS"); first = false; }
                String target = link.optString("url");
                String name = link.optString("text");
                row(name.isEmpty() ? "Open page" : name, target, () -> open(target));
            }
        }
    }

    private void more() {
        String[] options = {"Share clean link", "Share Markdown", "Refresh reader", "Open in Live"};
        new AlertDialog.Builder(this).setTitle("Page tools").setItems(options, (dialog, which) -> {
            if (which == 2) { open(url); return; }
            if (which == 3) { browse(url); return; }
            String shared = page.optString(which == 0 ? "clean" : "markdown");
            if (shared.getBytes(UTF_8).length > 120000) { toast("Text too large for Android sharing."); return; }
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shared);
            startActivity(Intent.createChooser(send, options[which]));
        }).show();
    }

    private void save() {
        if (archive.load(url) == null) store();
        else new AlertDialog.Builder(this).setTitle("Replace saved copy?")
                .setMessage("This will reset the comparison for this page.")
                .setPositiveButton("Replace", (d, w) -> store()).setNegativeButton("Cancel", null).show();
    }
    private void store() {
        try {
            archive.save(url, heading(), page.toString());
            toast("Saved for offline reading");
            article();
        } catch (IOException | android.database.SQLException e) { toast("Couldn’t save. " + e.getMessage()); }
    }
    private void library() {
        show(Screen.SAVED);
        label("ON THIS DEVICE");
        title("Saved pages");
        ArrayList<Archive.Item> items = archive.list();
        if (items.isEmpty()) text("Tap Save on a reader page to keep an offline copy.", 17, DIM, false);
        for (Archive.Item item : items) {
            row(item.title, DateFormat.getDateTimeInstance().format(new Date(item.date)) + "\n" + item.url, () -> {
                try {
                    page = new JSONObject(archive.load(item.url));
                    url = item.url;
                    offline = true;
                    article();
                } catch (JSONException e) { toast("Unreadable snapshot."); }
            });
            body.addView(button("Remove", TINT, RED, () ->
                    new AlertDialog.Builder(this).setTitle("Delete saved copy?").setMessage(item.title)
                            .setPositiveButton("Delete", (d, w) -> { archive.delete(item.url); library(); })
                            .setNegativeButton("Cancel", null).show()));
        }
    }
    private void compare() {
        String saved = archive.load(url);
        if (saved == null) { toast("No saved copy."); return; }
        String current = page.optString("text");
        JSONObject snapshot = page;
        show(Screen.CHANGES);
        label("SINCE LAST SAVE");
        title("What changed?");
        int token = generation;
        task = worker.submit(() -> {
            try {
                JSONObject previous = new JSONObject(saved);
                byte[] old = previous.getString("text").getBytes(UTF_8);
                JSONObject links = new JSONObject(Reader.render(1, destinations(previous).getBytes(UTF_8), destinations(snapshot), ""));
                JSONObject delta = new JSONObject(Reader.render(1, old, current, ""));
                runOnUiThread(() -> {
                    if (token != generation) return;
                    changes("NEW DESTINATIONS", links.optJSONArray("added"), 0xff12674a);
                    changes("MISSING DESTINATIONS", links.optJSONArray("removed"), RED);
                    changes("ADDED TEXT", delta.optJSONArray("added"), 0xff12674a);
                    changes("REMOVED TEXT", delta.optJSONArray("removed"), RED);
                });
            } catch (Exception e) {
                runOnUiThread(() -> { if (token == generation) toast("Couldn’t compare these pages."); });
            }
        });
    }
    private static String destinations(JSONObject data) throws JSONException {
        StringBuilder out = new StringBuilder();
        JSONArray links = data.getJSONArray("links");
        for (int i = 0; i < links.length(); i++) {
            out.append(links.getJSONObject(i).getString("url")).append('\n');
        }
        return out.toString();
    }

    private void changes(String name, JSONArray lines, int color) {
        label(name + "   " + lines.length());
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < lines.length(); i++) text.append(lines.optString(i)).append("\n\n");
        text(lines.length() == 0 ? "None" : text.toString(), 17, color, false).setTextIsSelectable(true);
    }

    // Explicit Live mode only. No JavaScript interface, file access or
    // custom-scheme dispatch. Live cookies never feed the reader.
    private void browse(String target) {
        try { Reader.secure(target); }
        catch (IOException e) { toast(e.getMessage()); return; }
        if (page != null && !offline) {
            history.push(url);
            if (history.size() > 80) history.removeLast();
        }
        url = target;
        page = null;
        show(Screen.LIVE);
        content.removeAllViews();
        live = new WebView(this);
        WebSettings settings = live.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSafeBrowsingEnabled(true);
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(live, false);
        live.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                try { Reader.secure(request.getUrl().toString()); return false; }
                catch (IOException e) { return true; }
            }
            @Override public void doUpdateVisitedHistory(WebView v, String location, boolean reload) {
                if (live != v) return;
                url = location;
                address.setText(location);
            }
            @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                if (live == view) {
                    show(Screen.ERROR);
                    title("Live page closed");
                    row("Retry", "Restart Live mode", () -> browse(url));
                }
                return true;
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest request, WebResourceError error) {
                if (v == live && request.isForMainFrame()) toast(error.getDescription().toString());
            }
        });
        content.addView(live);
        live.loadUrl(target);
    }

    @Override public void onBackPressed() {
        if (screen == Screen.SAVED && page == null) { home(); return; }
        if (live != null && live.canGoBack()) { live.goBack(); return; }
        if (screen == Screen.LINKS || screen == Screen.CHANGES || screen == Screen.SAVED) {
            article();
        } else if (screen == Screen.READER && offline) {
            page = null;
            url = "";
            library();
        } else if (!history.isEmpty()) {
            page = null;
            open(history.pop());
        } else if (screen != Screen.HOME) home();
        else super.onBackPressed();
    }
    @Override protected void onDestroy() {
        generation++;
        worker.shutdownNow();
        archive.close();
        if (live != null) { content.removeAllViews(); live.destroy(); }
        super.onDestroy();
    }
}
