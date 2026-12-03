package io.legohunter.bricklink.webgateway.api;

import java.util.Locale;
import java.util.Set;

import io.legohunter.bricklink.webgateway.api.LotController.InvalidRequestException;
import io.legohunter.bricklink.webgateway.catalog.CatalogDownloadService;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The catalog download endpoint: BrickLink's catalog items of one item type, or its categories, as the XML
 * file its Catalog Download page gives a signed-in member. Read-only on BrickLink. Needs the caller token.
 */
@RestController
public class CatalogController {

    static final String XML = "application/xml;charset=UTF-8";
    /** The item types the Catalog Download page offers. */
    private static final Set<String> ITEM_TYPES = Set.of("S", "P", "M", "B", "G", "C", "I", "O");

    private final CatalogDownloadService downloads;
    private final TokenAuthorizer tokens;

    public CatalogController(CatalogDownloadService downloads, TokenAuthorizer tokens) {
        this.downloads = downloads;
        this.tokens = tokens;
    }

    /**
     * @param view     {@code ITEMS} or {@code CATEGORIES}
     * @param itemType for {@code ITEMS}: one of BrickLink's item type letters, for example {@code S} sets,
     *                 {@code G} gear, {@code B} books
     */
    @GetMapping(path = "/catalog/download", produces = XML)
    public String download(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                           @RequestParam(name = "view") String view,
                           @RequestParam(name = "itemType", required = false) String itemType) {
        tokens.requireCaller(authorization);
        switch (view.toUpperCase(Locale.ROOT)) {
            case "CATEGORIES":
                return downloads.categories();
            case "ITEMS":
                String type = itemType == null ? "" : itemType.toUpperCase(Locale.ROOT);
                if (!ITEM_TYPES.contains(type)) {
                    throw new InvalidRequestException("view=ITEMS needs itemType, one of " + ITEM_TYPES.stream().sorted().toList());
                }
                return downloads.items(type);
            default:
                throw new InvalidRequestException("view must be ITEMS or CATEGORIES");
        }
    }
}
