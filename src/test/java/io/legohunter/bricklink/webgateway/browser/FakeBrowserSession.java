package io.legohunter.bricklink.webgateway.browser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A scriptable stand-in for the real browser. For the lot operations it behaves like the BrickLink
 * pages the gateway uses: it keeps a few lots and answers the data call, the image upload and the
 * inventory page submit from them.
 */
public class FakeBrowserSession implements BrowserSession {

    /** A lot as the fake BrickLink holds it. */
    public static class FakeLot {
        public boolean inStockroom = true;
        public String stockroomId = "C";
        public boolean customImage;
        public String extendedDescription = "";
        public boolean hasExtendedField = true;
        public FilePart uploaded;
    }

    /** A lot in another seller's store, as the fake BrickLink holds it. */
    public static class FakeStoreLot {
        public final String seller;
        public final long storeId;
        public final String extendedDescription;

        public FakeStoreLot(String seller, long storeId, String extendedDescription) {
            this.seller = seller;
            this.storeId = storeId;
            this.extendedDescription = extendedDescription;
        }
    }

    private static final String STORE_ORIGIN = "https://store.bricklink.com";

    public FetchResult nextResult = new FetchResult(200, "https://www.bricklink.com/my.asp");
    public RuntimeException nextFailure;
    public List<CookieInfo> jar = new ArrayList<>();
    public List<ImportedCookie> imported;
    public int fetches;
    public int closes;
    public boolean open;
    public final List<String> calls = new ArrayList<>();

    public final Map<Long, FakeLot> lots = new LinkedHashMap<>();
    /** When set, the lot pages answer as if the session were signed out. */
    public boolean lotPagesSignedOut;
    /** When set, BrickLink accepts a change but does not apply it. */
    public boolean ignoreWrites;

    /** Lots in other sellers' stores, by lot id. */
    public final Map<Long, FakeStoreLot> storeLots = new LinkedHashMap<>();
    /** When set, the store host answers only the firewall's challenge. */
    public boolean storeAnswersChallengeOnly;

    /** The forms posted to the Catalog Download page, in order. */
    public final List<Map<String, String>> catalogForms = new ArrayList<>();
    /** When set, what the Catalog Download page answers; otherwise a small catalog made from the form. */
    public String catalogBody;

    /** The for-sale calls made, in order, as full URLs. */
    public final List<String> forSaleUrls = new ArrayList<>();
    /** What the for-sale call answers. */
    public int forSaleStatus = 200;
    public String forSaleBody = "{\"total_count\":2,\"idColor\":11,\"rpp\":500,\"pi\":1,\"list\":["
            + "{\"idInv\":1,\"strSellerUsername\":\"a\",\"n4Qty\":5,\"mDisplaySalePrice\":\"US $0.05\"},"
            + "{\"idInv\":2,\"strSellerUsername\":\"b\",\"n4Qty\":9,\"mDisplaySalePrice\":\"US $0.06\"}],"
            + "\"returnCode\":0,\"returnMessage\":\"OK\",\"errorTicket\":0,\"procssingTime\":20}";

    /** The forms posted to the wanted-list store call, in order. */
    public final List<Map<String, String>> wantedStoreForms = new ArrayList<>();
    /** What the wanted-list store call answers. */
    public int wantedStoreStatus = 200;
    public String wantedStoreBody = "{\"result\":{\"missing_items\":[{\"idItem\":2594,\"idColor\":11,\"qtyUnavailable\":2}],"
            + "\"stores\":[{\"invOrders\":["
            + "{\"invID\":207312987,\"invNew\":\"N\",\"colorID\":11,\"itemID\":66721,\"invQty\":504,\"buyqty\":4,"
            + "\"unitCostRaw\":\"0.4100\",\"filledFI\":[{\"wantedID\":1810779884,\"qty\":4}]},"
            + "{\"invID\":313547441,\"invNew\":\"N\",\"colorID\":59,\"itemID\":166494,\"invQty\":51,\"buyqty\":1,"
            + "\"unitCostRaw\":\"1.6100\",\"filledFI\":[{\"wantedID\":1810779923,\"qty\":1}]}],"
            + "\"idStore\":1177319,\"nMatchingLotCnt\":2,\"idCountry\":\"US\",\"mMinBuy\":\"25.0000\"}],"
            + "\"total_lots\":2},\"idStore\":1177319,\"cartMap\":{},\"returnCode\":0,\"returnMessage\":\"OK\"}";

    /** The wanted-list items calls made, in order, as full URLs. */
    public final List<String> wantedListUrls = new ArrayList<>();
    /** What the wanted-list items call answers. */
    public int wantedListStatus = 200;
    public String wantedListBody = "{\"wantedItems\":["
            + "{\"idWanted\":1810779756,\"idWantedMore\":17760711,\"itemNo\":\"3023\",\"typeItem\":\"P\","
            + "\"wantedQty\":6,\"wantedQtyFilled\":0,\"wantedNew\":\"N\",\"wantedPrice\":0.0712,\"colorID\":5},"
            + "{\"idWanted\":1810779757,\"idWantedMore\":17760711,\"itemNo\":\"2654\",\"typeItem\":\"P\","
            + "\"wantedQty\":4,\"wantedQtyFilled\":0,\"wantedNew\":\"N\",\"wantedPrice\":0.0489,\"colorID\":11}],"
            + "\"returnCode\":0,\"returnMessage\":\"OK\"}";

    /** The forms posted to the wanted-list stores call, in order. */
    public final List<Map<String, String>> wantedStoresForms = new ArrayList<>();
    /** What the wanted-list stores call answers. */
    public int wantedStoresStatus = 200;
    public String wantedStoresBody = "{\"stores\":["
            + "{\"idStore\":1177319,\"strStoreName\":\"A Store\",\"nMatchingItemCnt\":2,\"nMatchingInvQty\":555,"
            + "\"idCountry\":\"US\",\"nFeedbackScore\":4321,\"mMinBuy\":\"25.0000\"},"
            + "{\"idStore\":42,\"strStoreName\":\"B Store\",\"nMatchingItemCnt\":1,\"nMatchingInvQty\":9,"
            + "\"idCountry\":\"DE\",\"nFeedbackScore\":880,\"mMinBuy\":\"0.0000\"}],"
            + "\"wantedItems\":[{\"idWanted\":1810779756},{\"idWanted\":1810779757}],"
            + "\"returnCode\":0,\"returnMessage\":\"OK\"}";

    @Override
    public FetchResult fetch(String url) {
        calls.add("fetch");
        fetches++;
        open = true;
        if (nextFailure != null) {
            throw nextFailure;
        }
        return nextResult;
    }

    @Override
    public HttpResult get(String url) {
        calls.add("get " + path(url));
        if (url.startsWith(STORE_ORIGIN)) {
            return storeAnswer(url);
        }
        if (url.contains("/ajax/clone/catalogifs.ajax")) {
            forSaleUrls.add(url);
            if (lotPagesSignedOut) {
                return new HttpResult(200, "https://identity.lego.com/en-US/login?code=SECRET", "<html>login</html>");
            }
            return new HttpResult(forSaleStatus, url, forSaleStatus == 200 ? forSaleBody : "");
        }
        if (url.contains("/ajax/renovate/wanted/getWantedListItems.ajax")) {
            if (lotPagesSignedOut) {
                return new HttpResult(200, "https://identity.lego.com/en-US/login?code=SECRET", "<html>login</html>");
            }
            wantedListUrls.add(url);
            return new HttpResult(wantedListStatus, url, wantedListStatus == 200 ? wantedListBody : "");
        }
        return page("<html>upload form</html>", url);
    }

    /** The store page states the store id in its script; the item detail call needs that id. */
    private HttpResult storeAnswer(String url) {
        if (storeAnswersChallengeOnly) {
            return new HttpResult(202, url, "");
        }
        FakeStoreLot lot = storeLots.get(lotId(url));
        if (url.contains("/ajax/clone/store/item.ajax")) {
            java.util.regex.Matcher sid = java.util.regex.Pattern.compile("sid=(\\d+)").matcher(url);
            if (lot == null || !sid.find() || Long.parseLong(sid.group(1)) != lot.storeId) {
                return new HttpResult(200, url,
                        "{\"returnCode\":-100,\"returnMessage\":\"SP Error : Item does not belong to seller\"}");
            }
            return new HttpResult(200, url, "{\"description\":\"short\",\"extDescription\":"
                    + (lot.extendedDescription == null ? "null" : quote(lot.extendedDescription))
                    + ",\"invID\":" + lotId(url) + ",\"returnCode\":0,\"returnMessage\":\"\"}");
        }
        String seller = url.substring(STORE_ORIGIN.length() + 1).replaceFirst("\\?.*", "");
        FakeStoreLot store = storeLots.values().stream().filter(s -> s.seller.equalsIgnoreCase(seller)).findFirst()
                .orElse(null);
        if (store == null) {
            return new HttpResult(200, url, "<html><body>Store not found</body></html>");
        }
        return new HttpResult(200, url, """
                <html><script>
                \tvar StoreFront = {};
                \tStoreFront.store = {
                \t\tname:\t\t\t'The Seller\\'s Store',
                \t\tusername:\t\t'%s',
                \t\tid:\t\t\t\t%d,
                \t\tminBuy:\t\t\t'EUR 10.00'
                \t};
                </script></html>
                """.formatted(store.seller, store.storeId));
    }

    @Override
    public HttpResult postForm(String url, Map<String, String> form) {
        calls.add("postForm " + path(url));
        if (lotPagesSignedOut) {
            return new HttpResult(200, "https://identity.lego.com/en-US/login?code=SECRET", "<html>login</html>");
        }
        if (url.contains("/ajax/renovate/wanted/getStoreItems.ajax")) {
            wantedStoreForms.add(new LinkedHashMap<>(form));
            return new HttpResult(wantedStoreStatus, url, wantedStoreStatus == 200 ? wantedStoreBody : "");
        }
        if (url.contains("/ajax/renovate/wanted/getStoreResult.ajax")) {
            wantedStoresForms.add(new LinkedHashMap<>(form));
            return new HttpResult(wantedStoresStatus, url, wantedStoresStatus == 200 ? wantedStoresBody : "");
        }
        if (url.contains("/catalogDownload.asp")) {
            catalogForms.add(new LinkedHashMap<>(form));
            String body = catalogBody != null ? catalogBody : "2".equals(form.get("viewType"))
                    ? """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <CATALOG>
                       <ITEM>
                          <CATEGORY>143</CATEGORY>
                          <CATEGORYNAME>(Other)</CATEGORYNAME>
                       </ITEM>
                    </CATALOG>
                    """
                    : """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <CATALOG>
                       <ITEM>
                          <ITEMTYPE>%s</ITEMTYPE>
                          <ITEMID>7750-1</ITEMID>
                          <ITEMNAME>Færge &amp;#40;Ferry&amp;#41;</ITEMNAME>
                       </ITEM>
                    </CATALOG>
                    """.formatted(form.get("itemType"));
            return new HttpResult(200, url, body);
        }
        long lotId = Long.parseLong(form.get("n4InvID"));
        FakeLot lot = lots.get(lotId);
        String list = lot == null ? "" : """
                {"invID":%d,"invStock":"%s","strStockID":"%s","invImgType":%s,"imgThumbnailURL":"//img.bricklink.com/t/%d.jpg","invExtended":%s}"""
                .formatted(lotId, lot.inStockroom ? "Y" : "N", lot.stockroomId,
                        lot.customImage ? "\"J\"" : "null", lotId, quote(lot.extendedDescription));
        return new HttpResult(200, url, "{\"returnCode\":0,\"returnMessage\":\"SUCC\",\"inventoryList\":[" + list + "]}");
    }

    @Override
    public HttpResult postFile(String url, String referer, String fieldName, FilePart file) {
        calls.add("postFile " + path(url) + " " + fieldName);
        FakeLot lot = lots.get(lotId(url));
        // Like BrickLink: a lot that already has a custom image keeps it.
        if (lot != null && !lot.customImage && !ignoreWrites) {
            lot.customImage = true;
            lot.uploaded = file;
        }
        return page("<html>uploaded</html>", url);
    }

    @Override
    public String submitPage(String pageUrl, String readySelector, List<PageAction> actions, String submitSelector,
                             String responseUrlPart) {
        calls.add("submitPage " + path(pageUrl) + " " + actions);
        if (lotPagesSignedOut) {
            throw new PageShapeException("The page did not show its form (ended at identity.lego.com/en-US/login)");
        }
        FakeLot lot = lots.get(lotId(pageUrl));
        if (lot == null) {
            throw new PageShapeException("The page did not show its form (ended at www.bricklink.com/v2/inventory_detail.page)");
        }
        for (PageAction action : actions) {
            switch (action) {
                case PageAction.Check check -> {
                    if (!lot.customImage) {
                        throw new PageShapeException("The page has no control " + check.selector());
                    }
                    if (!ignoreWrites) {
                        lot.customImage = false;
                    }
                }
                case PageAction.Fill fill -> {
                    if (!lot.hasExtendedField) {
                        throw new PageShapeException("The page has no control " + fill.selector());
                    }
                    if (!ignoreWrites) {
                        // BrickLink stores the text as HTML.
                        lot.extendedDescription = fill.value().replaceAll("&(?!(?:[a-zA-Z]+|#[0-9]+);)", "&amp;")
                                .replace("\"", "&quot;");
                    }
                }
            }
        }
        return "{\"returnCode\":0}";
    }

    @Override
    public List<CookieInfo> cookies() {
        return jar;
    }

    @Override
    public void replaceCookies(List<ImportedCookie> cookies) {
        calls.add("replaceCookies");
        imported = cookies;
    }

    @Override
    public void close() {
        calls.add("close");
        closes++;
        open = false;
    }

    @Override
    public boolean isOpen() {
        return open;
    }

    private HttpResult page(String body, String url) {
        if (lotPagesSignedOut) {
            return new HttpResult(200, "https://identity.lego.com/en-US/login?code=SECRET", "<html>login</html>");
        }
        return new HttpResult(200, url, body);
    }

    private static long lotId(String url) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:invID|itemID)=(\\d+)").matcher(url);
        if (!m.find()) {
            throw new IllegalArgumentException("no lot id in " + url);
        }
        return Long.parseLong(m.group(1));
    }

    private static String path(String url) {
        return url.replaceFirst("^https://www\\.bricklink\\.com", "").replaceFirst("\\?.*", "");
    }

    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }
}
