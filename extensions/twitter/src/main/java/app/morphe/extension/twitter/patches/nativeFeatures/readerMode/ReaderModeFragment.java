/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.twitter.patches.nativeFeatures.readerMode;

import static app.morphe.extension.shared.StringRef.str;

import android.app.Fragment;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;

public class ReaderModeFragment extends Fragment {

    private WebView webView;

    private String tweetId;

    // BOS security: no JavaScript-to-Java bridge; copy uses the web clipboard API.

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            tweetId = getArguments().getString(ReaderModeUtils.ARG_TWEET_ID);
        }
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {

        View rootView = inflater.inflate(ResourceUtils.getIdentifier(ResourceType.LAYOUT, "webview"), container, false);
        
        // View  progressBarView = inflater.inflate(Utils.getResourceIdentifier("progress_bar", "layout"), container, false);
        // ProgressBar progressBar = progressBarView.findViewById(Utils.getResourceIdentifier("progressbar", "id"));
        // progressBar.setVisibility(View.VISIBLE);

        webView = rootView.findViewById(ResourceUtils.getIdentifier(ResourceType.ID, "webview"));
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setAllowFileAccess(false);
        webView.getSettings().setAllowContentAccess(false);
        webView.getSettings().setAllowFileAccessFromFileURLs(false);
        webView.getSettings().setAllowUniversalAccessFromFileURLs(false);
        webView.getSettings().setDomStorageEnabled(false);
        webView.getSettings().setLoadWithOverviewMode(true);
        webView.getSettings().setUseWideViewPort(true);

        webView.setWebViewClient(new WebViewClient() {
            // BOS security: block navigation except https links to x.com/twitter.com.
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                return !(url.startsWith("https://x.com/") || url.startsWith("https://twitter.com/")
                        || url.startsWith("https://www.x.com/") || url.startsWith("https://www.twitter.com/"));
            }

            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return !(url.startsWith("https://x.com/") || url.startsWith("https://twitter.com/")
                        || url.startsWith("https://www.x.com/") || url.startsWith("https://www.twitter.com/"));
            }

            // @Override
            // public void onPageStarted(WebView view, String url, Bitmap favicon) {
            //     progressBar.setVisibility(View.VISIBLE);
            // }   
            @Override
            public void onPageFinished(WebView view, String url) {
                // progressBar.setVisibility(View.GONE);
                webView.evaluateJavascript(ReaderModeUtils.injectJS(), null);
            }
        });

        if (tweetId != null && !tweetId.isEmpty()) {
            loadDynamicUrl(tweetId);
        } else {
            webView.loadData(ReaderModeUtils.NO_CONTENT,"text/html", "UTF-8");
        }

        return rootView;
    }

    private void loadDynamicUrl(String tweetId) {

        new Thread(() -> {
            final String finalHtml = ReaderModeUtils.buildHtml(tweetId);

            if (isAdded() && getActivity() != null) {
                getActivity().runOnUiThread(() -> webView.loadDataWithBaseURL(
                        null, finalHtml, "text/html", "UTF-8", null));
            }
        }).start();
    }

    private String getHtmlFromUrl(String urlString) {
        StringBuilder content = new StringBuilder();
        HttpURLConnection conn = null;
        BufferedReader reader = null;

        try {
            URL url = new URL(urlString);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "TelegramBot");

            reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
            String line;
            while ((line = reader.readLine()) != null) {
                content.append(line);
            }
            reader.close();

        } catch (Exception e) {
            e.printStackTrace();
            return null;
        } finally {
            if (conn != null) conn.disconnect();
            try { if (reader != null) reader.close(); } catch (Exception ignore) {}
        }
        return content.toString();
    }
}