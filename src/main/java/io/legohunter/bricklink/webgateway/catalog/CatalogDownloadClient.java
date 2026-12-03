package io.legohunter.bricklink.webgateway.catalog;

import java.util.LinkedHashMap;
import java.util.Map;

import io.legohunter.bricklink.webgateway.browser.BrowserSession;
import io.legohunter.bricklink.webgateway.browser.BrowserSession.HttpResult;
import io.legohunter.bricklink.webgateway.config.GatewayProperties;
import io.legohunter.bricklink.webgateway.logging.SafeUrl;
import io.legohunter.bricklink.webgateway.lot.LotExceptions.UnexpectedPageException;
import org.springframework.stereotype.Component;

/**
 * The BrickLink website request behind the catalog download: the form of the Catalog Download page, posted
 * as a signed-in person's browser posts it, asking for XML.
 *
 * <p>The page offers the download only to a signed-in member. It reads BrickLink and changes nothing there.
 * Must run on the browser thread (through OperationQueue).
 */
@Component
public class CatalogDownloadClient {

    private static final String DOWNLOAD_PATH = "/catalogDownload.asp?a=a";
    /** What every catalog download starts and ends with. Anything else is a page, not the file. */
    private static final String ROOT_OPEN = "<CATALOG>";
    private static final String ROOT_CLOSE = "</CATALOG>";

    private final BrowserSession browser;
    private final String baseUrl;

    public CatalogDownloadClient(BrowserSession browser, GatewayProperties properties) {
        this.browser = browser;
        this.baseUrl = properties.baseUrl();
    }

    /** The catalog items of one item type, with year, weight and dimensions, as XML. */
    public String items(String itemType) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("viewType", "0");
        form.put("itemType", itemType);
        form.put("selYear", "Y");
        form.put("selWeight", "Y");
        form.put("selDim", "Y");
        form.put("itemTypeInv", "S");
        form.put("itemNo", "");
        form.put("downloadType", "X");
        return download(form, "the catalog download of item type " + itemType);
    }

    /** Every catalog category, as XML. */
    public String categories() {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("itemType", "S");
        form.put("viewType", "2");
        form.put("itemTypeInv", "S");
        form.put("itemNo", "");
        form.put("downloadType", "X");
        return download(form, "the category download");
    }

    private String download(Map<String, String> form, String what) {
        HttpResult result = browser.postForm(baseUrl + DOWNLOAD_PATH, form);
        String location = SafeUrl.of(result.finalUrl());
        if (result.httpStatus() != 200 || !location.startsWith("www.bricklink.com/")
                || location.contains("login") || location.contains("/auth/")) {
            throw new UnexpectedPageException("Unexpected answer from " + what + ": HTTP " + result.httpStatus()
                    + ", ended at " + location);
        }
        String body = result.body() == null ? "" : result.body().strip();
        // The file is a complete document: one cut short must not pass as a small catalog.
        if (!body.startsWith("<?xml") || !body.contains(ROOT_OPEN) || !body.endsWith(ROOT_CLOSE)) {
            throw new UnexpectedPageException("Expected a complete XML catalog from " + what + ", got "
                    + body.length() + " characters that are not one");
        }
        return body;
    }
}
