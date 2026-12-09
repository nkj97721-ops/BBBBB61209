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
        setContentView(root);

        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(16), 0, dp(8), 0);
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(48)));

        addressBar = new EditText(this);
        addressBar.setSingleLine(true);
        addressBar.setTextColor(WHITE);
        addressBar.setHintTextColor(0xFF888888);
        addressBar.setHint("Google");
        addressBar.setTextSize(14);
        addressBar.setPadding(dp(2), 0, dp(8), 0);
        addressBar.setBackgroundColor(BLACK);
        addressBar.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        addressBar.setImeOptions(EditorInfo.IME_ACTION_GO);
        top.addView(addressBar, new LinearLayout.LayoutParams(0, -1, 1));

        TextView refresh = makeTopButton("刷");
        top.addView(refresh, new LinearLayout.LayoutParams(dp(42), -1));
        refresh.setOnClickListener(v -> refreshPage());

        addressBar.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO ||
                    (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER &&
                            event.getAction() == KeyEvent.ACTION_DOWN)) {
                navigateFromAddressBar();
                return true;
            }
            return false;
        });
        addressBar.setOnLongClickListener(v -> {
            bookmarkCurrentPage();
            return true;
        });

        addWhiteRule(root);
        pageContainer = new FrameLayout(this);
        root.addView(pageContainer, new LinearLayout.LayoutParams(-1, 0, 1));

        webView = new WebView(this);
        webView.setBackgroundColor(BLACK);
        pageContainer.addView(webView, new FrameLayout.LayoutParams(-1, -1));
        homePage = buildHomePage();
        pageContainer.addView(homePage, new FrameLayout.LayoutParams(-1, -1));

        swipeDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (a == null || b == null) return false;
                float dx = b.getX() - a.getX();
                float dy = b.getY() - a.getY();
                if (Math.abs(dx) > dp(65) && Math.abs(dx) > Math.abs(dy) * 1.2f) {
                    switchTabBySwipe(dx < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }
        });
        View.OnTouchListener swipe = (v, event) -> {
            swipeDetector.onTouchEvent(event);
            return false;
        };
        webView.setOnTouchListener(swipe);
        homePage.setOnTouchListener(swipe);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER);
        bottom.setPadding(dp(8), 0, dp(8), 0);
        root.addView(bottom, new LinearLayout.LayoutParams(-1, dp(48)));
        addBottomAction(bottom, "找", this::findInPage);
        addBottomAction(bottom, "表", this::showTabs);
        addBottomAction(bottom, "新", () -> openTab(null, true));
        addBottomAction(bottom, "享", this::shareCurrentPage);
        bottom.setOnTouchListener(swipe);
    }

    private LinearLayout buildHomePage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);
        page.setPadding(dp(18), dp(12), dp(18), dp(12));
        page.setBackgroundColor(BLACK);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        scroll.addView(center, new ScrollView.LayoutParams(-1, -1));

        bookmarkGrid = new GridLayout(this);
        bookmarkGrid.setColumnCount(1);
        bookmarkGrid.setUseDefaultMargins(false);
        center.addView(bookmarkGrid, new LinearLayout.LayoutParams(-1, -2));
        rebuildBookmarkGrid();

        TextView add = new TextView(this);
        add.setText("+");
        add.setTextColor(WHITE);
        add.setTextSize(22);
        add.setGravity(Gravity.CENTER);
        add.setContentDescription("添加收藏网址");
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(-1, dp(48));
        center.addView(add, addParams);
        add.setOnClickListener(v -> promptAddBookmark());
        return page;
    }

    private void rebuildBookmarkGrid() {
        if (bookmarkGrid == null) return;
        bookmarkGrid.removeAllViews();
        for (int i = 0; i < bookmarks.size(); i++) {
            final String url = bookmarks.get(i);
            TextView link = new TextView(this);
            link.setText(url);
            link.setTextColor(WHITE);
            link.setTextSize(14);
            link.setGravity(Gravity.CENTER);
            link.setSingleLine(true);
            link.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            link.setPadding(dp(4), 0, dp(4), 0);
            GridLayout.LayoutParams row = new GridLayout.LayoutParams();
            row.width = -1;
            row.height = dp(48);
            bookmarkGrid.addView(link, row);
            if (i < bookmarks.size() - 1) addWhiteRule(bookmarkGrid);
            link.setOnClickListener(v -> navigateTo(url));
            link.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this)
                        .setMessage("删除收藏网址？")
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
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(18), dp(8), dp(18), dp(8));
        list.setBackgroundColor(BLACK);

        AlertDialog dialog = new AlertDialog.Builder(this).setView(list)
                .setNegativeButton("关", null)
                .setPositiveButton("新", (d, w) -> openTab(null, true))
                .create();

        for (int i = 0; i < tabs.size(); i++) {
            final int index = i;
            BrowserTab tab = tabs.get(i);
            String label = tab.title == null || tab.title.isEmpty() ? "新标签页" : tab.title;
            TextView item = new TextView(this);
            item.setText((i == activeTab ? "●  " : "○  ") + label);
            item.setTextColor(WHITE);
            item.setTextSize(14);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setSingleLine(true);
            item.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            item.setPadding(dp(8), 0, dp(8), 0);
            list.addView(item, new LinearLayout.LayoutParams(-1, dp(52)));
            addWhiteRule(list);
            item.setOnClickListener(v -> {
                dialog.dismiss();
                switchTab(index);
            });
            final float[] down = new float[2];
            item.setOnTouchListener((v, event) -> {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    down[0] = event.getX();
                    down[1] = event.getY();
                } else if (event.getAction() == MotionEvent.ACTION_UP) {
                    float dx = event.getX() - down[0];
                    if (Math.abs(dx) > dp(55)) {
                        closeTab(index);
                        dialog.dismiss();
                        showTabsIfAny();
                        return true;
                    }
                }
                return false;
            });
        }
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.black);
            dialog.getWindow().setLayout((int)(getResources().getDisplayMetrics().widthPixels * 0.88f), -2);
        }
    }

    private void closeTab(int index) {
        if (tabs.size() == 1) {
            tabs.set(0, new BrowserTab(null, "新标签页"));
            activeTab = 0;
            showHome();
            return;
        }
        tabs.remove(index);
        if (index < activeTab) activeTab--;
        else if (index == activeTab) activeTab = Math.min(index, tabs.size() - 1);
        switchTab(activeTab);
    }

    private void showTabsIfAny() {
        if (!tabs.isEmpty()) showTabs();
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
                type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE;
        boolean link = type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE;
        String target = extra != null && (link || image) ? extra : currentUrl();
        if (target == null) target = "";
        final String selected = target;

        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setPadding(dp(20), dp(10), dp(20), dp(10));
        menu.setBackgroundColor(BLACK);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(menu).create();

        addContextItem(menu, "新标签页打开", () -> openTab(selected.isEmpty() ? null : selected, true), dialog);
        addContextItem(menu, "后台打开", () -> openTab(selected.isEmpty() ? null : selected, false), dialog);
        addContextItem(menu, "分享", () -> shareText(selected.isEmpty() ? currentUrl() : selected), dialog);
        if (image && !selected.isEmpty()) {
            addContextItem(menu, "保存图片到相册", () ->
                    enqueueDownload(selected, webView.getSettings().getUserAgentString(), null, "image/*"), dialog);
            addContextItem(menu, "Google 以图搜图", () -> searchByImage(selected), dialog);
        }
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.black);
            dialog.getWindow().setGravity(Gravity.CENTER);
            dialog.getWindow().setLayout((int)(getResources().getDisplayMetrics().widthPixels * 0.82f), -2);
        }
    }

    private void addContextItem(LinearLayout parent, String label, Runnable action, AlertDialog dialog) {
        TextView item = new TextView(this);
        item.setText(label);
        item.setTextColor(WHITE);
        item.setTextSize(15);
        item.setGravity(Gravity.CENTER);
        parent.addView(item, new LinearLayout.LayoutParams(-1, dp(52)));
        addWhiteRule(parent);
        item.setOnClickListener(v -> {
            dialog.dismiss();
            action.run();
        });
    }

    private void addWhiteRule(android.view.ViewGroup parent) {
        View line = new View(this);
        line.setBackgroundColor(WHITE);
        parent.addView(line, new android.view.ViewGroup.LayoutParams(-1, dp(1)));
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
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_PICTURES, fileName);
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
        button.setTextSize(15);
        button.setGravity(Gravity.CENTER);
        button.setBackgroundColor(BLACK);
        button.setContentDescription("刷新");
        return button;
    }

    private void addBottomAction(LinearLayout parent, String symbol, Runnable action) {
        TextView button = new TextView(this);
        button.setText(symbol);
        button.setTextColor(WHITE);
        button.setTextSize(15);
        button.setGravity(Gravity.CENTER);
        button.setBackgroundColor(BLACK);
        button.setContentDescription("找".equals(symbol) ? "页内查找" :
                "表".equals(symbol) ? "标签页" :
                "新".equals(symbol) ? "新标签页" : "分享");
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
