package io.legohunter.bricklink.webgateway.wanted;

import java.util.List;

import io.legohunter.bricklink.webgateway.forsale.PacedReader;
import io.legohunter.bricklink.webgateway.wanted.WantedStoreClient.StoreItems;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Reads which items of a wanted list one store has, with the signed-in session.
 *
 * <p>A paced read: it shares the pace, the budget and the suspension of the for-sale read (see
 * {@link PacedReader}). It changes nothing on BrickLink, so the stockroom guard does not apply.
 */
@Service
public class WantedStoreService {

    private static final Logger log = LoggerFactory.getLogger(WantedStoreService.class);

    private final PacedReader reader;
    private final WantedStoreClient client;

    public WantedStoreService(PacedReader reader, WantedStoreClient client) {
        this.reader = reader;
        this.client = client;
    }

    /**
     * @return BrickLink's answer as it sent it
     * @see PacedReader#read for what can stop the read
     */
    public String items(long storeId, List<Long> wantedItemIds, boolean excludeBelowQuantity, boolean excludeOverPrice) {
        StoreItems result = reader.read(() -> client.items(storeId, wantedItemIds, excludeBelowQuantity, excludeOverPrice));
        log.info("Wanted-list lots of store {} read ({} wanted items asked, {} lots match, {} items missing)", storeId,
                wantedItemIds.size(), result.matchingLots(), result.missingItems());
        return result.json();
    }
}
