package com.nkj97721.browser;

import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.view.Gravity;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONArray;
import org.json.JSONException;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class MainActivity extends android.app.Activity {
    private static final int BLACK = Color.BLACK;
    private static final int WHITE = Color.WHITE;
    private static final int PANEL = 0xFF111111;
    private static final int MUTED = 0xFF9E9E9E;
    private static final String PREFS = "browser_prefs";
    private static final String BOOKMARKS = "bookmarks_json";

    private final List<String> bookmarks = new ArrayList<>();
    private final List<BrowserTab> tabs = new ArrayList<>();
    private int activeTab = -1;

    private LinearLayout root;
    private EditText addressBar;
    private FrameLayout pageContainer;
    private LinearLayout homePage;
    private GridLayout bookmarkGrid;
    private WebView webView;
    private GestureDetector swipeDetector;

    private static class BrowserTab {
        String url;
        String title;

        BrowserTab(String url, String title) {
            this.url = url;
            this.title = title;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        window.setStatusBarColor(BLACK);
        window.setNavigationBarColor(BLACK);
        if (Build.VERSION.SDK_INT >= 29) {
            window.setNavigationBarContrastEnforced(false);
        }

        loadBookmarks();
        buildInterface();
        configureWebView();

        tabs.add(new BrowserTab(null, "新标签页"));
        activeTab = 0;
        showHome();
    }

    private void buildInterface() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BLACK);
        root.setFitsSystemWindows(false);
        setContentView(root);

        // Android 15 enforces edge-to-edge for apps targeting API 35.
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(8), dp(7), dp(8), dp(7));
        topBar.setBackgroundColor(BLACK);
        root.addView(topBar, new LinearLayout.LayoutParams(-1, dp(58)));

        addressBar = new EditText(this);
        addressBar.setSingleLine(true);
        addressBar.setTextColor(WHITE);
        addressBar.setHintTextColor(0xFF777777);
        addressBar.setHint("搜索 Google 或输入网址");
        addressBar.setTextSize(15);
        addressBar.setPadding(dp(14), 0, dp(12), 0);
        addressBar.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        addressBar.setImeOptions(EditorInfo.IME_ACTION_GO);
        addressBar.setBackground(roundDrawable(PANEL, dp(13), 0xFF282828));
        topBar.addView(addressBar, new LinearLayout.LayoutParams(0, dp(43), 1));

        TextView refreshButton = makeTopButton("↻");
        LinearLayout.LayoutParams refreshParams = new LinearLayout.LayoutParams(dp(44), dp(43));
        refreshParams.leftMargin = dp(7);
        topBar.addView(refreshButton, refreshParams);
        refreshButton.setOnClickListener(v -> refreshPage());

        addressBar.setOnEditorActionListener((v, actionId, event) -> {
            boolean enter = actionId == EditorInfo.IME_ACTION_GO ||
                    (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER &&
                            event.getAction() == KeyEvent.ACTION_DOWN);
            if (enter) {
                navigateFromAddressBar();
                return true;
            }
            return false;
        });
        // Long-pressing the address field saves the current URL as a favorite.
        addressBar.setOnLongClickListener(v -> {
            bookmarkCurrentPage();
            return true;
        });

        pageContainer = new FrameLayout(this);
        pageContainer.setBackgroundColor(BLACK);
        root.addView(pageContainer, new LinearLayout.LayoutParams(-1, 0, 1));

        webView = new WebView(this);
        webView.setBackgroundColor(BLACK);
        pageContainer.addView(webView, new FrameLayout.LayoutParams(-1, -1));

        homePage = buildHomePage();
        pageContainer.addView(homePage, new FrameLayout.LayoutParams(-1, -1));

        swipeDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > dp(85) && Math.abs(dx) > Math.abs(dy) * 1.25f) {
                    switchTabBySwipe(dx < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }
        });
        webView.setOnTouchListener((v, event) -> {
            swipeDetector.onTouchEvent(event);
            return false;
        });
        homePage.setOnTouchListener((v, event) -> {
            swipeDetector.onTouchEvent(event);
            return false;
        });

        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER);
        bottomBar.setBackgroundColor(BLACK);
        bottomBar.setPadding(dp(3), dp(4), dp(3), dp(4));
        root.addView(bottomBar, new LinearLayout.LayoutParams(-1, dp(56)));
        addBottomAction(bottomBar, "⌕\n查找", this::findInPage);
        addBottomAction(bottomBar, "▤\n标签", this::showTabs);
        addBottomAction(bottomBar, "＋\n新标签", () -> openTab(null, true));
        addBottomAction(bottomBar, "↗\n分享", this::shareCurrentPage);
    }

    private LinearLayout buildHomePage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        page.setPadding(dp(18), dp(34), dp(18), dp(12));
        page.setBackgroundColor(BLACK);

        TextView logo = new TextView(this);
        logo.setText("Google");
        logo.setTextColor(WHITE);
        logo.setTextSize(32);
        logo.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        logo.setGravity(Gravity.CENTER);
        page.addView(logo, new LinearLayout.LayoutParams(-1, dp(54)));

        TextView subtitle = new TextView(this);
        subtitle.setText("搜索，或打开一个收藏网址");
        subtitle.setTextColor(MUTED);
        subtitle.setTextSize(13);
        subtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(-1, dp(34));
        subParams.bottomMargin = dp(26);
        page.addView(subtitle, subParams);

        ScrollView scrollView = new ScrollView(this);
        page.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1));
        bookmarkGrid = new GridLayout(this);
        bookmarkGrid.setColumnCount(2);
        bookmarkGrid.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
        bookmarkGrid.setUseDefaultMargins(false);
        scrollView.addView(bookmarkGrid, new ScrollView.LayoutParams(-1, -2));
        rebuildBookmarkGrid();

        TextView add = new TextView(this);
        add.setText("＋  添加收藏网址");
        add.setTextColor(WHITE);
        add.setTextSize(14);
        add.setGravity(Gravity.CENTER);
        add.setBackground(roundDrawable(0xFF151515, dp(12), 0xFF303030));
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(-1, dp(48));
        addParams.topMargin = dp(14);
        page.addView(add, addParams);
        add.setOnClickListener(v -> promptAddBookmark());
        return page;
    }

    private void rebuildBookmarkGrid() {
        if (bookmarkGrid == null) return;
        bookmarkGrid.removeAllViews();
        for (String url : bookmarks) {
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(7), dp(10), dp(7), dp(10));
            tile.setBackground(roundDrawable(0xFF101010, dp(13), 0xFF282828));

            TextView symbol = new TextView(this);
            symbol.setText(bookmarkSymbol(url));
            symbol.setTextColor(WHITE);
            symbol.setTextSize(19);
            symbol.setGravity(Gravity.CENTER);
            symbol.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            tile.addView(symbol, new LinearLayout.LayoutParams(-1, dp(29)));

            TextView host = new TextView(this);
            host.setText(bookmarkTitle(url));
            host.setTextColor(WHITE);
            host.setTextSize(13);
            host.setGravity(Gravity.CENTER);
            host.setSingleLine(true);
            host.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tile.addView(host, new LinearLayout.LayoutParams(-1, dp(23)));

            TextView address = new TextView(this);
            address.setText(url.replaceFirst("^https?://", ""));
            address.setTextColor(MUTED);
            address.setTextSize(10);
            address.setGravity(Gravity.CENTER);
            address.setSingleLine(true);
            address.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            tile.addView(address, new LinearLayout.LayoutParams(-1, dp(18)));

            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = 0;
            params.height = dp(105);
            params.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            params.setMargins(dp(5), dp(5), dp(5), dp(5));
            bookmarkGrid.addView(tile, params);

            tile.setOnClickListener(v -> navigateTo(url));
            tile.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this)
                        .setTitle("删除收藏")
                        .setMessage("从首页移除\n" + url + "？")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除", (dialog, which) -> {
                            bookmarks.remove(url);
                            saveBookmarks();
                            rebuildBookmarkGrid();
                        }).show();
                return true;
            });
        }
    }

    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setDefaultTextEncodingName("UTF-8");

        // Prefer the modern algorithmic darkening feature; fall back to legacy Force Dark.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, true);
        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            WebSettingsCompat.setForceDark(settings, WebSettingsCompat.FORCE_DARK_ON);
        }

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (activeTab >= 0 && activeTab < tabs.size() && title != null && !title.isEmpty()) {
                    tabs.get(activeTab).title = title;
                }
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                if (scheme != null && (scheme.equals("http") || scheme.equals("https"))) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Exception ignored) {
                    toast("无法打开此链接");
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                addressBar.setText(url);
                if (activeTab >= 0 && activeTab < tabs.size()) {
                    tabs.get(activeTab).url = url;
                    tabs.get(activeTab).title = url;
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                addressBar.setText(url);
                if (activeTab >= 0 && activeTab < tabs.size()) {
                    tabs.get(activeTab).url = url;
                    String title = view.getTitle();
                    if (title != null && !title.isEmpty()) tabs.get(activeTab).title = title;
                }
            }
        });

        webView.setOnLongClickListener(v -> {
            showPageContextMenu();
            return true;
        });
        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, contentLength) ->
                enqueueDownload(url, userAgent, contentDisposition, mimeType));
    }

    private void navigateFromAddressBar() {
        String raw = addressBar.getText().toString().trim();
        if (raw.isEmpty()) return;
        String url = normalizeInput(raw);
        hideKeyboard();
        navigateTo(url);
    }

    private String normalizeInput(String raw) {
        String value = raw.trim();
        if (value.matches("(?i)^(https?://|file://|about:|data:).+")) return value;
        if (value.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) return value;
        boolean looksLikeHost = value.matches("(?i)^(localhost|[a-z0-9-]+(\\.[a-z0-9-]+)+)(:\\d+)?(/.*)?$");
        if (looksLikeHost && !value.contains(" ")) return "https://" + value;
        try {
            return "https://www.google.com/search?q=" +
                    URLEncoder.encode(value, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return "https://www.google.com/";
        }
    }

    private void navigateTo(String url) {
        if (activeTab < 0 || activeTab >= tabs.size()) {
            tabs.add(new BrowserTab(null, "新标签页"));
            activeTab = tabs.size() - 1;
        }
        tabs.get(activeTab).url = url;
        tabs.get(activeTab).title = url;
        addressBar.setText(url);
        homePage.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        webView.loadUrl(url);
    }

    private void refreshPage() {
        if (webView.getVisibility() == View.VISIBLE && webView.getUrl() != null) {
            webView.reload();
        } else {
            addressBar.setText("");
            showHome();
        }
    }

    private void showHome() {
        addressBar.setText("");
        webView.stopLoading();
        webView.setVisibility(View.GONE);
        homePage.setVisibility(View.VISIBLE);
        rebuildBookmarkGrid();
    }

    private void openTab(String url, boolean foreground) {
        tabs.add(new BrowserTab(url, url == null ? "新标签页" : url));
        if (foreground) {
            activeTab = tabs.size() - 1;
            if (url == null) showHome();
            else navigateTo(url);
        } else {
            toast("已在后台新建标签页");
        }
    }

    private void switchTab(int index) {
        if (index < 0 || index >= tabs.size()) return;
        activeTab = index;
        BrowserTab tab = tabs.get(index);
        if (tab.url == null || tab.url.isEmpty()) {
            showHome();
        } else {
            addressBar.setText(tab.url);
            homePage.setVisibility(View.GONE);
            webView.setVisibility(View.VISIBLE);
            if (!tab.url.equals(webView.getUrl())) webView.loadUrl(tab.url);
        }
    }

    private void switchTabBySwipe(int direction) {
        if (tabs.size() < 2) return;
        int next = (activeTab + direction + tabs.size()) % tabs.size();
        switchTab(next);
        toast("标签页 " + (next + 1) + "/" + tabs.size());
    }

    private void showTabs() {
        if (tabs.isEmpty()) return;
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < tabs.size(); i++) {
            BrowserTab tab = tabs.get(i);
            String name = (tab.title == null || tab.title.isEmpty()) ? "新标签页" : tab.title;
            if (name.length() > 36) name = name.substring(0, 36) + "…";
            labels.add((i == activeTab ? "●  " : "○  ") + (i + 1) + ". " + name);
        }

        ListView list = new ListView(this);
        list.setBackgroundColor(BLACK);
        list.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            @NonNull
            @Override
            public View getView(int position, View convertView, @NonNull android.view.ViewGroup parent) {
                TextView item = (TextView) super.getView(position, convertView, parent);
                item.setTextColor(WHITE);
                item.setBackgroundColor(BLACK);
                item.setPadding(dp(18), dp(13), dp(18), dp(13));
                return item;
            }
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("标签页（点击切换，长按关闭）")
                .setView(list)
                .setNegativeButton("关闭", null)
                .setNeutralButton("新标签页", (d, w) -> openTab(null, true))
                .create();

        list.setOnItemClickListener((parent, view, position, id) -> {
            dialog.dismiss();
            switchTab(position);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            if (tabs.size() == 1) {
                tabs.set(0, new BrowserTab(null, "新标签页"));
                activeTab = 0;
                showHome();
            } else {
                tabs.remove(position);
                if (position < activeTab) activeTab--;
                else if (position == activeTab) activeTab = Math.min(position, tabs.size() - 1);
                switchTab(activeTab);
            }
            dialog.dismiss();
            toast("标签页已关闭");
            return true;
        });
        dialog.show();
    }

    private void findInPage() {
        if (webView.getVisibility() != View.VISIBLE) {
            toast("请先打开网页");
            return;
        }

        EditText query = new EditText(this);
        query.setSingleLine(true);
        query.setTextColor(WHITE);
        query.setHintTextColor(MUTED);
        query.setHint("输入要查找的文字");
        query.setBackground(roundDrawable(PANEL, dp(9), 0xFF333333));
        query.setPadding(dp(12), dp(8), dp(12), dp(8));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("页内查找")
                .setView(query)
                .setNegativeButton("关闭", (d, w) -> webView.clearMatches())
                .setPositiveButton("查找", (d, w) -> {
                    String text = query.getText().toString();
                    if (!text.isEmpty()) {
                        webView.findAllAsync(text);
                        webView.findNext(true);
                    }
                }).create();
        dialog.setOnDismissListener(d -> webView.clearMatches());
        dialog.show();
    }

    private void shareCurrentPage() {
        String url = currentUrl();
        if (url == null || url.isEmpty()) {
            toast("当前没有可分享的网页");
            return;
        }
        shareText(url);
    }

    private void showPageContextMenu() {
        WebView.HitTestResult hit = webView.getHitTestResult();
        int type = hit == null ? WebView.HitTestResult.UNKNOWN_TYPE : hit.getType();
        String extra = hit == null ? null : hit.getExtra();

        boolean image = type == WebView.HitTestResult.IMAGE_TYPE ||
                type == WebView.HitTestResult.SRC_IMAGE_TYPE ||
                type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE;
        boolean link = type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE;
        String target = (extra != null && (link || image)) ? extra : currentUrl();
        if (target == null) target = "";

        List<String> labels = new ArrayList<>(Arrays.asList("在新标签页打开", "后台打开", "分享"));
        List<Runnable> actions = new ArrayList<>();
        final String selected = target;
        actions.add(() -> openTab(selected.isEmpty() ? null : selected, true));
        actions.add(() -> openTab(selected.isEmpty() ? null : selected, false));
        actions.add(() -> shareText(selected.isEmpty() ? currentUrl() : selected));

        if (image && !selected.isEmpty()) {
            labels.add("保存图片");
            actions.add(() -> enqueueDownload(selected, webView.getSettings().getUserAgentString(), null, "image/*"));
            labels.add("以图搜图（Google）");
            actions.add(() -> searchByImage(selected));
        }

        new AlertDialog.Builder(this)
                .setItems(labels.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .show();
    }

    private void shareText(String text) {
        if (text == null || text.isEmpty()) return;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(intent, "分享链接"));
    }

    private void searchByImage(String imageUrl) {
        Uri lens = Uri.parse("https://lens.google.com/uploadbyurl")
                .buildUpon().appendQueryParameter("url", imageUrl).build();
        openTab(lens.toString(), true);
    }

    private void enqueueDownload(String url, String userAgent, String contentDisposition, String mimeType) {
        try {
            DownloadManager manager = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
            request.setTitle(fileName);
            request.setDescription("黑曜浏览器下载");
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
            if (userAgent != null) request.addRequestHeader("User-Agent", userAgent);
            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null) request.addRequestHeader("Cookie", cookie);
            String referer = currentUrl();
            if (referer != null && !referer.isEmpty()) request.addRequestHeader("Referer", referer);
            manager.enqueue(request);
            toast("已开始下载，完成后可在下载目录查看");
        } catch (Exception e) {
            toast("下载失败：" + e.getMessage());
        }
    }

    private void bookmarkCurrentPage() {
        String url = addressBar.getText().toString().trim();
        if (url.isEmpty()) url = currentUrl();
        if (url == null || url.isEmpty() || url.startsWith("about:")) {
            toast("当前没有可收藏的网址");
            return;
        }
        promptSaveBookmark(url);
    }

    private void promptAddBookmark() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("https://example.com");
        input.setTextColor(WHITE);
        input.setHintTextColor(MUTED);
        input.setPadding(dp(12), dp(8), dp(12), dp(8));
        input.setBackground(roundDrawable(PANEL, dp(9), 0xFF333333));

        new AlertDialog.Builder(this)
                .setTitle("添加收藏网址")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("添加", (dialog, which) -> {
                    String value = input.getText().toString().trim();
                    if (!value.isEmpty()) promptSaveBookmark(normalizeInput(value));
                }).show();
    }

    private void promptSaveBookmark(String url) {
        if (bookmarks.contains(url)) {
            toast("这个网址已经收藏了");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("收藏网址")
                .setMessage(bookmarkTitle(url) + "\n" + url)
                .setNegativeButton("取消", null)
                .setPositiveButton("收藏", (dialog, which) -> {
                    bookmarks.add(url);
                    saveBookmarks();
                    rebuildBookmarkGrid();
                    toast("已添加到首页收藏");
                }).show();
    }

    private void loadBookmarks() {
        String json = getSharedPreferences(PREFS, MODE_PRIVATE).getString(BOOKMARKS, null);
        if (json == null) {
            bookmarks.addAll(Arrays.asList(
                    "https://google.com",
                    "https://gemini.google.com",
                    "https://chatgpt.com",
                    "https://x.com",
                    "https://www.instagram.com",
                    "https://www.pixiv.net"
            ));
            return;
        }
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                String value = array.optString(i, "");
                if (!value.isEmpty() && !bookmarks.contains(value)) bookmarks.add(value);
            }
        } catch (JSONException ignored) {
            bookmarks.add("https://google.com");
        }
    }

    private void saveBookmarks() {
        JSONArray array = new JSONArray();
        for (String url : bookmarks) array.put(url);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(BOOKMARKS, array.toString()).apply();
    }

    private String currentUrl() {
        String url = webView == null ? null : webView.getUrl();
        if (url == null || url.isEmpty()) {
            if (activeTab >= 0 && activeTab < tabs.size()) return tabs.get(activeTab).url;
        }
        return url;
    }

    private String bookmarkTitle(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null || host.isEmpty()) return url;
            return host.startsWith("www.") ? host.substring(4) : host;
        } catch (Exception e) {
            return url;
        }
    }

    private String bookmarkSymbol(String url) {
        String host = bookmarkTitle(url).toLowerCase(Locale.ROOT);
        if (host.contains("google")) return "G";
        if (host.contains("gemini")) return "✦";
        if (host.contains("chatgpt")) return "◉";
        if (host.equals("x.com")) return "𝕏";
        if (host.contains("instagram")) return "◎";
        if (host.contains("pixiv")) return "P";
        return host.isEmpty() ? "↗" : host.substring(0, 1).toUpperCase(Locale.ROOT);
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            imm.hideSoftInputFromWindow(addressBar.getWindowToken(), 0);
            addressBar.clearFocus();
        } catch (Exception ignored) { }
    }

    private TextView makeTopButton(String text) {
        TextView button = new TextView(this);
        button.setText(text);
        button.setTextColor(WHITE);
        button.setTextSize(25);
        button.setGravity(Gravity.CENTER);
        button.setBackground(roundDrawable(PANEL, dp(12), 0xFF282828));
        return button;
    }

    private void addBottomAction(LinearLayout parent, String label, Runnable action) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextColor(WHITE);
        button.setTextSize(12);
        button.setGravity(Gravity.CENTER);
        button.setLineSpacing(0, 0.95f);
        parent.addView(button, new LinearLayout.LayoutParams(0, -1, 1));
        button.setOnClickListener(v -> action.run());
    }

    private GradientDrawable roundDrawable(int color, int radius, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        if (strokeColor != 0) drawable.setStroke(dp(1), strokeColor);
        return drawable;
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.getVisibility() == View.VISIBLE && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        if (webView != null && webView.getVisibility() == View.VISIBLE) {
            showHome();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.stopLoading();
            webView.setWebChromeClient(null);
            webView.setWebViewClient(null);
            webView.destroy();
        }
        super.onDestroy();
    }
}
