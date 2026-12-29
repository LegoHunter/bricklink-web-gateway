package io.legohunter.bricklink.webgateway.wanted;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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
 * The BrickLink website request behind the wanted-list store read: the call the wanted list's "Buy"
 * page makes when a store is opened ({@code getStoreItems.ajax}), sent with the signed-in session's
 * cookies. One request answers which of the given wanted-list items one store has, with the lot, the
 * quantity in stock and the price of each, and which it does not have.
 *
 * <p>It is a form post, as the page sends it, but it is a search: it fills no cart and changes nothing
 * on BrickLink. The wanted-list items belong to the account the session is signed in to. Must run on
 * the browser thread (through OperationQueue).
 */
@Component
public class WantedStoreClient {

    private static final String PATH = "/ajax/renovate/wanted/getStoreItems.ajax";
    /** How BrickLink says no to a client it has seen too often. */
    private static final Set<Integer> REFUSALS = Set.of(401, 403, 429);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final BrowserSession browser;
    private final String baseUrl;
    private final String host;

    public WantedStoreClient(BrowserSession browser, GatewayProperties properties) {
        this.browser = browser;
        this.baseUrl = properties.baseUrl();
        this.host = SafeUrl.of(properties.baseUrl() + "/");
    }

    /**
     * @param json         BrickLink's answer as it sent it
     * @param matchingLots how many of the store's lots fill a wanted-list item
     * @param missingItems how many wanted-list items the store does not have, or not enough of
     */
    public record StoreItems(String json, int matchingLots, int missingItems) {
    }

    /**
     * @param storeId              BrickLink's number of the store
     * @param wantedItemIds        BrickLink's numbers of the wanted-list items to look for
     * @param excludeBelowQuantity leave out a lot that holds fewer pieces than the wanted list asks for
     * @param excludeOverPrice     leave out a lot priced above the wanted list's maximum price
     * @throws ForSaleRefusedException if BrickLink refused the request
     * @throws UnexpectedPageException if BrickLink answered something else than the store's lots
     */
    public StoreItems items(long storeId, List<Long> wantedItemIds, boolean excludeBelowQuantity,
                            boolean excludeOverPrice) {
        // The fields, their order and the comma before the first id are the page's own.
        Map<String, String> form = new LinkedHashMap<>();
        form.put("listWantedList", "");
        form.put("listWantedItems", wantedItemIds.stream().map(id -> "," + id).collect(Collectors.joining()));
        form.put("listWantedItemsMandatory", "");
        form.put("idStore", Long.toString(storeId));
        form.put("exclude_lot_belowqty", Boolean.toString(excludeBelowQuantity));
        form.put("exclude_lot_overprice", Boolean.toString(excludeOverPrice));

        HttpResult result = browser.postForm(baseUrl + PATH, form);
        if (REFUSALS.contains(result.httpStatus())) {
            throw new ForSaleRefusedException(result.httpStatus());
        }
        String location = SafeUrl.of(result.finalUrl());
        if (result.httpStatus() != 200 || !location.startsWith(host)) {
            throw new UnexpectedPageException("Unexpected answer from the wanted-list store call: HTTP "
                    + result.httpStatus() + ", ended at " + location);
        }
        JsonNode json;
        try {
            json = MAPPER.readTree(result.body() == null ? "" : result.body());
        } catch (JsonProcessingException e) {
            json = null;
        }
        if (json == null || !json.isObject()) {
            throw new UnexpectedPageException("Expected JSON from the wanted-list store call");
        }
        // A list that is missing must not pass as a store that has nothing.
        JsonNode stores = json.path("result").path("stores");
        JsonNode missing = json.path("result").path("missing_items");
        if (json.path("returnCode").asInt(Integer.MIN_VALUE) != 0 || !stores.isArray() || !missing.isArray()) {
            throw new UnexpectedPageException("The wanted-list store call answered returnCode "
                    + json.path("returnCode").asText("<missing>") + " without the store's lots");
        }
        int lots = 0;
        for (JsonNode store : stores) {
            lots += store.path("invOrders").size();
        }
        return new StoreItems(result.body(), lots, missing.size());
    }
}
