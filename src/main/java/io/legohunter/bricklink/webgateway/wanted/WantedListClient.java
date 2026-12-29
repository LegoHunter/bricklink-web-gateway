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
 * Two BrickLink website requests of the wanted list's "Buy" page, sent with the signed-in session's
 * cookies:
 * <ul>
 *   <li>the items of one wanted list ({@code getWantedListItems.ajax}), each with BrickLink's number of
 *       the line, the quantity still wanted, the condition and the maximum price;</li>
 *   <li>the stores that have lots for wanted-list items ({@code getStoreResult.ajax}), each with how
 *       many of the items it has, its country, feedback score and minimum buy.</li>
 * </ul>
 * Both only search: they fill no cart and change nothing on BrickLink. The wanted lists belong to the
 * account the session is signed in to. Must run on the browser thread (through OperationQueue).
 *
 * <p>The requests are the ones the page's own script ({@code wantedBuyEntry.build.js}) makes. Which
 * fields BrickLink's answers hold beyond the ones checked here is not relied on: an answer is passed
 * on as BrickLink sent it.
 */
@Component
public class WantedListClient {

    private static final String ITEMS_PATH = "/ajax/renovate/wanted/getWantedListItems.ajax";
    private static final String STORES_PATH = "/ajax/renovate/wanted/getStoreResult.ajax";
    /** How BrickLink says no to a client it has seen too often. */
    private static final Set<Integer> REFUSALS = Set.of(401, 403, 429);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final BrowserSession browser;
    private final String baseUrl;
    private final String host;

    public WantedListClient(BrowserSession browser, GatewayProperties properties) {
        this.browser = browser;
        this.baseUrl = properties.baseUrl();
        this.host = SafeUrl.of(properties.baseUrl() + "/");
    }

    /**
     * @param json  BrickLink's answer as it sent it
     * @param count how many entries the answer's list holds
     */
    public record Answer(String json, int count) {
    }

    /**
     * @param wantedListId BrickLink's number of the wanted list ({@code wantedMoreID} in the address of
     *                     the list's page)
     * @throws ForSaleRefusedException if BrickLink refused the request
     * @throws UnexpectedPageException if BrickLink answered something else than the list's items
     */
    public Answer items(long wantedListId) {
        HttpResult result = browser.get(baseUrl + ITEMS_PATH + "?idWantedMore=" + wantedListId);
        return answer(result, "wantedItems", "wanted-list items call");
    }

    /**
     * The stores are searched as the page searches them when it opens: anywhere in the world, in any
     * currency, without the account's disliked stores and without stores that do not ship to the
     * account's country.
     *
     * @param wantedListIds        whole wanted lists to find stores for
     * @param wantedItemIds        single wanted-list items to find stores for
     * @param excludeBelowQuantity do not count a lot that holds fewer pieces than the wanted list asks for
     * @param excludeOverPrice     do not count a lot priced above the wanted list's maximum price
     * @throws ForSaleRefusedException if BrickLink refused the request
     * @throws UnexpectedPageException if BrickLink answered something else than the stores
     */
    public Answer stores(List<Long> wantedListIds, List<Long> wantedItemIds, boolean excludeBelowQuantity,
                         boolean excludeOverPrice) {
        // The fields, their order and the comma before the first id are the page's own.
        Map<String, String> form = new LinkedHashMap<>();
        form.put("location_type", "0");
        form.put("use_currency_filter", "false");
        form.put("instant_pmt_only", "false");
        form.put("exclude_disliked", "true");
        form.put("exclude_donotship", "true");
        form.put("exclude_lot_belowqty", Boolean.toString(excludeBelowQuantity));
        form.put("exclude_lot_overprice", Boolean.toString(excludeOverPrice));
        form.put("listWantedList", commaBeforeEach(wantedListIds));
        form.put("listWantedItems", commaBeforeEach(wantedItemIds));
        form.put("listWantedItemsMandatory", "");

        return answer(browser.postForm(baseUrl + STORES_PATH, form), "stores", "wanted-list stores call");
    }

    private static String commaBeforeEach(List<Long> ids) {
        return ids.stream().map(id -> "," + id).collect(Collectors.joining());
    }

    private Answer answer(HttpResult result, String listField, String call) {
        if (REFUSALS.contains(result.httpStatus())) {
            throw new ForSaleRefusedException(result.httpStatus());
        }
        String location = SafeUrl.of(result.finalUrl());
        if (result.httpStatus() != 200 || !location.startsWith(host)) {
            throw new UnexpectedPageException("Unexpected answer from the " + call + ": HTTP " + result.httpStatus()
                    + ", ended at " + location);
        }
        JsonNode json;
        try {
            json = MAPPER.readTree(result.body() == null ? "" : result.body());
        } catch (JsonProcessingException e) {
            json = null;
        }
        if (json == null || !json.isObject()) {
            throw new UnexpectedPageException("Expected JSON from the " + call);
        }
        // A list that is missing must not pass as a list that is empty.
        JsonNode list = json.path(listField);
        if (json.path("returnCode").asInt(Integer.MIN_VALUE) != 0 || !list.isArray()) {
            throw new UnexpectedPageException("The " + call + " answered returnCode "
                    + json.path("returnCode").asText("<missing>") + " without its list");
        }
        return new Answer(result.body(), list.size());
    }
}
