package com.theieltsspells.testing.infrastructure.crawl;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.LoadState;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.List;

@Component
public class PlaywrightPageRenderer {

    private static final double NAVIGATION_TIMEOUT_MS = 25_000;
    private static final double NETWORK_IDLE_TIMEOUT_MS = 8_000;
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36";

    public FetchedPage render(URI uri) {
        try (Playwright playwright = Playwright.create();
             Browser browser = launchChromium(playwright);
             BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                     .setUserAgent(USER_AGENT)
                     .setLocale("en-US"))) {
            Page page = context.newPage();
            page.route("**/*", route -> {
                try {
                    JdkCrawlPageFetcher.validatePublicHttpUri(URI.create(route.request().url()));
                    route.resume();
                } catch (IllegalArgumentException | IllegalStateException exception) {
                    route.abort();
                }
            });
            page.setDefaultTimeout(NAVIGATION_TIMEOUT_MS);
            page.navigate(uri.toString());
            try {
                page.waitForLoadState(LoadState.NETWORKIDLE,
                        new Page.WaitForLoadStateOptions().setTimeout(NETWORK_IDLE_TIMEOUT_MS));
            } catch (TimeoutError ignored) {
                // Some sites keep background analytics sockets open; proceed with rendered DOM.
            }
            page.waitForTimeout(1_500);
            String finalUrl = page.url();
            URI resolvedUri = finalUrl != null && !finalUrl.isBlank() ? URI.create(finalUrl) : uri;
            return new FetchedPage(resolvedUri, "text/html", page.content());
        } catch (PlaywrightException exception) {
            throw new IllegalStateException("Không thể render trang bằng Playwright: " + exception.getMessage(), exception);
        }
    }

    private Browser launchChromium(Playwright playwright) {
        List<String> channels = List.of("", "chrome", "msedge");
        PlaywrightException lastError = null;
        for (String channel : channels) {
            try {
                BrowserType.LaunchOptions options = new BrowserType.LaunchOptions().setHeadless(true);
                if (!channel.isEmpty()) {
                    options.setChannel(channel);
                }
                return playwright.chromium().launch(options);
            } catch (PlaywrightException exception) {
                lastError = exception;
            }
        }
        throw new IllegalStateException(
                "Trình duyệt Playwright/Chromium chưa sẵn sàng trên máy chủ: "
                        + (lastError != null ? lastError.getMessage() : "unknown error"),
                lastError
        );
    }
}
