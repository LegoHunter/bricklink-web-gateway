package io.legohunter.bricklink.webgateway.api;

import java.util.regex.Pattern;

import io.legohunter.bricklink.webgateway.api.LotController.InvalidRequestException;
import io.legohunter.bricklink.webgateway.store.StoreLotService;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * The store endpoint: the Extended Description of a lot in another seller's store. Read-only on
 * BrickLink. Needs the caller token.
 */
@RestController
public class StoreController {

    /**
     * The seller name goes into the address of a BrickLink page, so only the characters BrickLink
     * user names are made of pass.
     */
    private static final Pattern SELLER_USERNAME = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private final StoreLotService storeLots;
    private final TokenAuthorizer tokens;

    public StoreController(StoreLotService storeLots, TokenAuthorizer tokens) {
        this.storeLots = storeLots;
        this.tokens = tokens;
    }

    public record StoreLotExtendedDescription(String sellerUsername, long lotId, String extendedDescription) {
    }

    @GetMapping("/stores/{sellerUsername}/lots/{lotId}/extended-description")
    public StoreLotExtendedDescription extendedDescription(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @PathVariable String sellerUsername, @PathVariable long lotId) {
        tokens.requireCaller(authorization);
        if (!SELLER_USERNAME.matcher(sellerUsername).matches() || lotId <= 0) {
            throw new InvalidRequestException("The address needs a BrickLink seller user name and a lot id");
        }
        return new StoreLotExtendedDescription(sellerUsername, lotId,
                storeLots.extendedDescription(sellerUsername, lotId));
    }
}
