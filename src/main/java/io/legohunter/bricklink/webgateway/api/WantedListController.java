package io.legohunter.bricklink.webgateway.api;

import java.util.HashSet;
import java.util.List;

import io.legohunter.bricklink.webgateway.api.LotController.InvalidRequestException;
import io.legohunter.bricklink.webgateway.wanted.WantedListService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * The wanted-list endpoints that start a plan: the items of a wanted list, and the stores that have
 * lots for them, as the calls of BrickLink's own "Buy" page answer them. Read-only on BrickLink.
 */
@RestController
public class WantedListController {

    /** A selection of several whole lists is possible on the page; more than a few is not expected. */
    static final int MAX_LISTS = 20;

    private final WantedListService wantedLists;
    private final TokenAuthorizer tokens;

    public WantedListController(WantedListService wantedLists, TokenAuthorizer tokens) {
        this.wantedLists = wantedLists;
        this.tokens = tokens;
    }

    /**
     * Give whole lists, single items, or both; at least one of them.
     *
     * @param wantedListIds        BrickLink's numbers of whole wanted lists
     * @param wantedItemIds        BrickLink's numbers of single wanted-list items
     * @param excludeBelowQuantity do not count a lot that holds fewer pieces than the wanted list asks for
     * @param excludeOverPrice     do not count a lot priced above the wanted list's maximum price
     */
    public record StoresRequest(List<Long> wantedListIds, List<Long> wantedItemIds, boolean excludeBelowQuantity,
                                boolean excludeOverPrice) {
    }

    /**
     * Needs the caller token. The gateway sets the pace, as for the for-sale read, and all paced reads
     * share one budget.
     *
     * @param wantedListId BrickLink's number of the wanted list, of the account the gateway is signed in to
     */
    @GetMapping(path = "/wanted/lists/{wantedListId}/items", produces = MediaType.APPLICATION_JSON_VALUE)
    public String items(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                        @PathVariable long wantedListId) {
        tokens.requireCaller(authorization);
        if (wantedListId <= 0) {
            throw new InvalidRequestException("The read needs the number of a wanted list");
        }
        return wantedLists.items(wantedListId);
    }

    /**
     * Needs the caller token. A post because the list of items can be long; it changes nothing. The
     * gateway sets the pace, as for the for-sale read, and all paced reads share one budget.
     */
    @PostMapping(path = "/wanted/stores", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public String stores(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                         @RequestBody StoresRequest request) {
        tokens.requireCaller(authorization);
        List<Long> lists = request.wantedListIds() == null ? List.of() : request.wantedListIds();
        List<Long> items = request.wantedItemIds() == null ? List.of() : request.wantedItemIds();
        if (lists.isEmpty() && items.isEmpty()) {
            throw new InvalidRequestException("The read needs a wanted list id or wanted item ids");
        }
        if (lists.size() > MAX_LISTS || items.size() > WantedStoreController.MAX_ITEMS) {
            throw new InvalidRequestException("The read takes at most " + MAX_LISTS + " wanted list ids and "
                    + WantedStoreController.MAX_ITEMS + " wanted item ids");
        }
        if (invalid(lists) || invalid(items)) {
            throw new InvalidRequestException("Every id must be a positive number and be given once");
        }
        return wantedLists.stores(List.copyOf(lists), List.copyOf(items), request.excludeBelowQuantity(),
                request.excludeOverPrice());
    }

    private static boolean invalid(List<Long> ids) {
        return ids.stream().anyMatch(id -> id == null || id <= 0) || new HashSet<>(ids).size() != ids.size();
    }
}
