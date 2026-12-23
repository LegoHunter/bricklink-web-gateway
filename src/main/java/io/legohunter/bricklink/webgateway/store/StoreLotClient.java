package io.legohunter.bricklink.webgateway.store;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.legohunter.bricklink.webgateway.browser.BrowserSession;
import io.legohunter.bricklink.webgateway.browser.BrowserSession.HttpResult;
import io.legohunter.bricklink.webgateway.config.GatewayProperties;
import io.legohunter.bricklink.webgateway.logging.SafeUrl;
import io.legohunter.bricklink.webgateway.lot.LotExceptions.UnexpectedPageException;
import org.springframework.stereotype.Component;

/**
 * The BrickLink website requests behind reading the Extended Description of another seller's lot.
 *
 * <p>BrickLink shows that text only in the seller's store. The store's item detail call
 * ({@code item.ajax}) answers it, but only when it is given the seller's numeric id, which the
 * for-sale list of the catalog does not carry. So a read is two requests: the seller's store page,
 * which states the id in its script, and then the item detail call. The store host sits behind the
 * firewall's JavaScript challenge, which is why this runs in the browser.
 *
 * <p>Both requests only read. Must run on the browser thread (through OperationQueue).
 */
@Component
public class StoreLotClient {

    private static final String ITEM_PATH = "/ajax/clone/store/item.ajax";
    /** The store page's script: {@code StoreFront.store = { name: '...', username: '...', id: 496779, ...}}. */
    private static final Pattern STORE_BLOCK = Pattern.compile("StoreFront\\.store\\s*=\\s*\\{(.{0,2000}?)\\bid:\\s*(\\d+)",
            Pattern.DOTALL);
    private static final Pattern STORE_USERNAME = Pattern.compile("\\busername:\\s*'([^']*)'");
    /** What the item detail call answers for a lot the seller does not (or no longer) have. */
    private static final int NOT_THE_SELLERS_LOT = -100;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final BrowserSession browser;
    private final String storeBaseUrl;
    private final String storeHost;
    private final Duration minimumGap;

    public StoreLotClient(BrowserSession browser, GatewayProperties properties) {
        this.browser = browser;
        this.storeBaseUrl = properties.storeBaseUrl();
        this.storeHost = SafeUrl.of(properties.storeBaseUrl() + "/");
        this.minimumGap = properties.minRequestGap();
    }

    /**
     * @return the lot's Extended Description as BrickLink stores it (HTML; empty when the lot has
     *         none), or empty if the seller's store does not have the lot
     * @throws UnexpectedPageException if BrickLink answered something else than the store
     */
    public Optional<String> extendedDescription(String sellerUsername, long lotId) {
        long storeId = storeId(sellerUsername, lotId);
        pause();
        HttpResult result = browser.get(storeBaseUrl + ITEM_PATH + "?invID=" + lotId + "&sid=" + storeId);
        requireStoreAnswer(result, "the store's item detail call");
        JsonNode json;
        try {
            json = MAPPER.readTree(result.body());
        } catch (JsonProcessingException e) {
            throw new UnexpectedPageException("Expected JSON from the store's item detail call");
        }
        if (json == null || !json.isObject()) {
            throw new UnexpectedPageException("Expected JSON from the store's item detail call");
        }
        int returnCode = json.path("returnCode").asInt(Integer.MIN_VALUE);
        if (returnCode == NOT_THE_SELLERS_LOT) {
            return Optional.empty();
        }
        if (returnCode != 0 || json.path("invID").asLong(-1) != lotId) {
            throw new UnexpectedPageException("The store's item detail call answered returnCode "
                    + json.path("returnCode").asText("<missing>"));
        }
        JsonNode text = json.path("extDescription");
        return Optional.of(text.isTextual() ? text.asText() : "");
    }

    /** Opens the seller's store at the lot, as the catalog's link to the lot does, and reads the store id. */
    private long storeId(String sellerUsername, long lotId) {
        HttpResult page = browser.get(storeBaseUrl + "/" + sellerUsername + "?itemID=" + lotId);
        requireStoreAnswer(page, "the seller's store page");
        String body = page.body() == null ? "" : page.body();
        Matcher store = STORE_BLOCK.matcher(body);
        if (!store.find()) {
            throw new UnexpectedPageException("The seller's store page does not state a store id ("
                    + body.length() + " characters)");
        }
        Matcher username = STORE_USERNAME.matcher(store.group(1));
        if (!username.find() || !username.group(1).equalsIgnoreCase(sellerUsername)) {
            throw new UnexpectedPageException("The store page is not the store of the seller asked for");
        }
        return Long.parseLong(store.group(2));
    }

    private void requireStoreAnswer(HttpResult result, String what) {
        String location = SafeUrl.of(result.finalUrl());
        if (result.httpStatus() != 200 || !location.startsWith(storeHost)) {
            throw new UnexpectedPageException("Unexpected answer from " + what + ": HTTP " + result.httpStatus()
                    + ", ended at " + location);
        }
    }

    /** The two requests of one read are spaced like any two BrickLink operations. */
    private void pause() {
        try {
            TimeUnit.NANOSECONDS.sleep(minimumGap.toNanos());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
