package io.legohunter.bricklink.webgateway.api;

import java.util.Locale;
import java.util.regex.Pattern;

import io.legohunter.bricklink.webgateway.api.LotController.InvalidRequestException;
import io.legohunter.bricklink.webgateway.forsale.ForSaleService;
import io.legohunter.bricklink.webgateway.forsale.ForSaleStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The for-sale endpoints: one page of the lots sellers offer of a catalog item, as BrickLink's own
 * for-sale call answers it, and the state of those reads. Read-only on BrickLink.
 */
@RestController
public class ForSaleController {

    private static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}");

    private final ForSaleService forSale;
    private final TokenAuthorizer tokens;

    public ForSaleController(ForSaleService forSale, TokenAuthorizer tokens) {
        this.forSale = forSale;
        this.tokens = tokens;
    }

    /**
     * Needs the caller token. The gateway sets the pace: a read waits for its turn before BrickLink is
     * asked, so an answer can take as long as the pause between two reads, and longer behind others.
     *
     * @param itemId    BrickLink's internal number of the catalog item (not its item number)
     * @param color     BrickLink colour id; left out for every colour
     * @param condition {@code N} or {@code U}; left out for both
     * @param shipsTo   two-letter country the seller must ship to; left out for any
     * @param page      page number, from 1; a page holds at most 500 lots, cheapest first
     */
    @GetMapping(path = "/catalog/items/{itemId}/for-sale", produces = MediaType.APPLICATION_JSON_VALUE)
    public String forSale(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                          @PathVariable long itemId,
                          @RequestParam(name = "color", defaultValue = "0") int color,
                          @RequestParam(name = "condition", defaultValue = "") String condition,
                          @RequestParam(name = "shipsTo", defaultValue = "") String shipsTo,
                          @RequestParam(name = "page", defaultValue = "1") int page) {
        tokens.requireCaller(authorization);
        String cond = condition.toUpperCase(Locale.ROOT);
        String country = shipsTo.toUpperCase(Locale.ROOT);
        if (itemId <= 0 || color < 0 || page < 1 || page > 1000) {
            throw new InvalidRequestException("The read needs an item id, and a colour id and page that are not negative");
        }
        if (!cond.isEmpty() && !cond.equals("N") && !cond.equals("U")) {
            throw new InvalidRequestException("condition must be N or U");
        }
        if (!country.isEmpty() && !COUNTRY.matcher(country).matches()) {
            throw new InvalidRequestException("shipsTo must be a two-letter country code");
        }
        return forSale.page(itemId, color, cond, country, page);
    }

    /**
     * The state of the paced reads (this one and the wanted-list store read): the reads since the gateway
     * started, the budget and whether they are suspended. Open: it does not contact BrickLink.
     */
    @GetMapping("/catalog/for-sale/status")
    public ForSaleStatus status() {
        return forSale.status();
    }
}
