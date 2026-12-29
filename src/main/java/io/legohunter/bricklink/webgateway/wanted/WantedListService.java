package io.legohunter.bricklink.webgateway.wanted;

import java.util.List;

import io.legohunter.bricklink.webgateway.forsale.PacedReader;
import io.legohunter.bricklink.webgateway.wanted.WantedListClient.Answer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Reads the items of a wanted list, and the stores that have lots for wanted-list items, with the
 * signed-in session.
 *
 * <p>Paced reads: they share the pace, the budget and the suspension of the for-sale read (see
 * {@link PacedReader}). They change nothing on BrickLink, so the stockroom guard does not apply.
 */
@Service
public class WantedListService {

    private static final Logger log = LoggerFactory.getLogger(WantedListService.class);

    private final PacedReader reader;
    private final WantedListClient client;

    public WantedListService(PacedReader reader, WantedListClient client) {
        this.reader = reader;
        this.client = client;
    }

    /**
     * @return BrickLink's answer as it sent it
     * @see PacedReader#read for what can stop the read
     */
    public String items(long wantedListId) {
        Answer result = reader.read(() -> client.items(wantedListId));
        log.info("Wanted list {} read ({} items)", wantedListId, result.count());
        return result.json();
    }

    /**
     * @return BrickLink's answer as it sent it
     * @see PacedReader#read for what can stop the read
     */
    public String stores(List<Long> wantedListIds, List<Long> wantedItemIds, boolean excludeBelowQuantity,
                         boolean excludeOverPrice) {
        Answer result = reader.read(
                () -> client.stores(wantedListIds, wantedItemIds, excludeBelowQuantity, excludeOverPrice));
        log.info("Stores for wanted-list items read ({} lists and {} items asked, {} stores)", wantedListIds.size(),
                wantedItemIds.size(), result.count());
        return result.json();
    }
}
