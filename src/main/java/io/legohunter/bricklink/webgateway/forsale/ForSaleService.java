package io.legohunter.bricklink.webgateway.forsale;

import io.legohunter.bricklink.webgateway.forsale.ForSaleClient.Page;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Reads the for-sale lots of a catalog item with the signed-in session, one page at a time.
 *
 * <p>A paced read: see {@link PacedReader}. The read changes nothing on BrickLink, so the stockroom
 * guard does not apply.
 */
@Service
public class ForSaleService {

    private static final Logger log = LoggerFactory.getLogger(ForSaleService.class);

    private final PacedReader reader;
    private final ForSaleClient client;

    public ForSaleService(PacedReader reader, ForSaleClient client) {
        this.reader = reader;
        this.client = client;
    }

    /**
     * @return BrickLink's answer as it sent it
     * @see PacedReader#read for what can stop the read
     */
    public String page(long itemId, int colorId, String condition, String shipsTo, int page) {
        Page result = reader.read(() -> client.page(itemId, colorId, condition, shipsTo, page));
        log.info("For-sale lots of item {} colour {} condition {} page {} read ({} of {} lots)", itemId, colorId,
                condition.isEmpty() ? "any" : condition, page, result.lots(), result.totalCount());
        return result.json();
    }

    public ForSaleStatus status() {
        return reader.status();
    }
}
