package io.legohunter.bricklink.webgateway.api;

import java.util.HashSet;
import java.util.List;

import io.legohunter.bricklink.webgateway.api.LotController.InvalidRequestException;
import io.legohunter.bricklink.webgateway.wanted.WantedStoreService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * The wanted-list store endpoint: which items of a wanted list one store has, as BrickLink's own
 * "Buy" page call answers it. Read-only on BrickLink.
 */
@RestController
public class WantedStoreController {

    /** 226 items in one request are known to work; BrickLink's own limit is not known. */
    static final int MAX_ITEMS = 500;

    private final WantedStoreService stores;
    private final TokenAuthorizer tokens;

    public WantedStoreController(WantedStoreService stores, TokenAuthorizer tokens) {
        this.stores = stores;
        this.tokens = tokens;
    }

    /**
     * @param wantedItemIds        BrickLink's numbers of the wanted-list items to look for; they belong to
     *                             the account the gateway is signed in to
     * @param excludeBelowQuantity leave out a lot that holds fewer pieces than the wanted list asks for
     * @param excludeOverPrice     leave out a lot priced above the wanted list's maximum price
     */
    public record StoreItemsRequest(List<Long> wantedItemIds, boolean excludeBelowQuantity, boolean excludeOverPrice) {
    }

    /**
     * Needs the caller token. A post because the list of items is long; it changes nothing. The gateway
     * sets the pace, as for the for-sale read, and both share one budget.
     *
     * @param storeId BrickLink's number of the store (not the seller's user name)
     */
    @PostMapping(path = "/wanted/stores/{storeId}/items", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public String items(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                        @PathVariable long storeId, @RequestBody StoreItemsRequest request) {
        tokens.requireCaller(authorization);
        List<Long> ids = request.wantedItemIds();
        if (storeId <= 0 || ids == null || ids.isEmpty() || ids.size() > MAX_ITEMS) {
            throw new InvalidRequestException("The read needs a store id and 1 to " + MAX_ITEMS + " wanted item ids");
        }
        if (ids.stream().anyMatch(id -> id == null || id <= 0) || new HashSet<>(ids).size() != ids.size()) {
            throw new InvalidRequestException("Every wanted item id must be a positive number and be given once");
        }
        return stores.items(storeId, List.copyOf(ids), request.excludeBelowQuantity(), request.excludeOverPrice());
    }
}
