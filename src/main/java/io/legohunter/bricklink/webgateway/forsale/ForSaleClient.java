package io.legohunter.bricklink.webgateway.forsale;

import java.util.Set;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.legohunter.bricklink.webgateway.browser.BrowserSession;
import io.legohunter.bricklink.webgateway.browser.BrowserSession.HttpResult;
import io.legohunter.bricklink.webgateway.config.GatewayProperties;
import io.legohunter.bricklink.webgateway.forsale.ForSaleExceptions.ForSaleRefusedException;
import io.legohunter.bricklink.webgateway.logging.SafeUrl;
import io.legohunter.bricklink.webgateway.lot.LotExceptions.UnexpectedPageException;
import org.springframework.stereotype.Component;

/**
 * The BrickLink website request behind the for-sale read: the call the catalog's "for sale" tab makes
 * ({@code catalogifs.ajax}), sent with the signed-in session's cookies.
 *
 * <p>It reads BrickLink and changes nothing there. BrickLink sorts the lots by price, lowest first,
 * and gives at most 500 a page. Must run on the browser thread (through OperationQueue).
 */
@Component
public class ForSaleClient {

    /** The most BrickLink gives on one page; it answers "Invalid request" to more. */
    public static final int PAGE_SIZE = 500;

    private static final String PATH = "/ajax/clone/catalogifs.ajax";
    /** How BrickLink says no to a client it has seen too often. */
    private static final Set<Integer> REFUSALS = Set.of(401, 403, 429);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final BrowserSession browser;
    private final String baseUrl;
    private final String host;

    public ForSaleClient(BrowserSession browser, GatewayProperties properties) {
        this.browser = browser;
        this.baseUrl = properties.baseUrl();
        this.host = SafeUrl.of(properties.baseUrl() + "/");
    }

    /** One page of an item's for-sale lots, with how many there are in all. */
    public record Page(String json, int totalCount, int lots) {
    }

    /**
     * @param itemId    BrickLink's internal number of the catalog item (not its item number)
     * @param colorId   BrickLink colour id, or 0 for every colour
     * @param condition {@code N}, {@code U}, or empty for both
     * @param shipsTo   two-letter country the seller must ship to, or empty for any
     * @param page      page number, from 1
     * @return BrickLink's answer as it sent it
     * @throws ForSaleRefusedException if BrickLink refused the request
     * @throws UnexpectedPageException if BrickLink answered something else than a for-sale list
     */
    public Page page(long itemId, int colorId, String condition, String shipsTo, int page) {
        StringBuilder url = new StringBuilder(baseUrl).append(PATH).append("?itemid=").append(itemId);
        if (colorId > 0) {
            url.append("&color=").append(colorId);
        }
        if (!condition.isEmpty()) {
            url.append("&cond=").append(condition);
        }
        if (!shipsTo.isEmpty()) {
            url.append("&ss=").append(shipsTo);
        }
        url.append("&rpp=").append(PAGE_SIZE).append("&iconly=0&pi=").append(page);

        HttpResult result = browser.get(url.toString());
        if (REFUSALS.contains(result.httpStatus())) {
            throw new ForSaleRefusedException(result.httpStatus());
        }
        String location = SafeUrl.of(result.finalUrl());
        if (result.httpStatus() != 200 || !location.startsWith(host)) {
            throw new UnexpectedPageException("Unexpected answer from the for-sale call: HTTP " + result.httpStatus()
                    + ", ended at " + location);
        }
        JsonNode json;
        try {
            json = MAPPER.readTree(result.body() == null ? "" : result.body());
        } catch (JsonProcessingException e) {
            json = null;
        }
        if (json == null || !json.isObject()) {
            throw new UnexpectedPageException("Expected JSON from the for-sale call");
        }
        // A list that is missing must not pass as an empty one.
        if (json.path("returnCode").asInt(Integer.MIN_VALUE) != 0 || !json.path("total_count").isInt()
                || !json.path("list").isArray()) {
            throw new UnexpectedPageException("The for-sale call answered returnCode "
                    + json.path("returnCode").asText("<missing>") + " without a for-sale list");
        }
        return new Page(result.body(), json.path("total_count").asInt(), json.path("list").size());
    }
}
