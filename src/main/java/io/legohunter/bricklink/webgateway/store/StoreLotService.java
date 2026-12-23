package io.legohunter.bricklink.webgateway.store;

import io.legohunter.bricklink.webgateway.browser.OperationQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Reads the Extended Description of another seller's lot from that seller's store, for the pricing
 * crawl of lego-data-ingress.
 *
 * <p>It reads a public store page and changes nothing on BrickLink, so the stockroom guard does not
 * apply and the state of the signed-in session is not checked: a visitor who is not signed in sees
 * the same text. It runs on the browser thread like every other operation, so it never runs beside a
 * lot change and is spaced from the operation before it.
 */
@Service
public class StoreLotService {

    private static final Logger log = LoggerFactory.getLogger(StoreLotService.class);

    private final OperationQueue queue;
    private final StoreLotClient client;

    public StoreLotService(OperationQueue queue, StoreLotClient client) {
        this.queue = queue;
        this.client = client;
    }

    /** @throws StoreLotNotFoundException if the seller's store does not have the lot */
    public String extendedDescription(String sellerUsername, long lotId) {
        String text = queue.run(() -> client.extendedDescription(sellerUsername, lotId))
                .orElseThrow(() -> new StoreLotNotFoundException(sellerUsername, lotId));
        log.info("Extended Description of lot {} read from the store of seller {} ({} characters)", lotId,
                sellerUsername, text.length());
        return text;
    }

    /** The seller's store does not have this lot: sold, removed, or never the seller's. */
    public static class StoreLotNotFoundException extends RuntimeException {
        public StoreLotNotFoundException(String sellerUsername, long lotId) {
            super("The store of seller " + sellerUsername + " has no lot " + lotId);
        }
    }
}
