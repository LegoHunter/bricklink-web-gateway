package io.legohunter.bricklink.webgateway.catalog;

import java.util.function.Supplier;

import io.legohunter.bricklink.webgateway.browser.BrowserException;
import io.legohunter.bricklink.webgateway.browser.OperationQueue;
import io.legohunter.bricklink.webgateway.lot.LotExceptions.SessionUnavailableException;
import io.legohunter.bricklink.webgateway.lot.LotExceptions.UnexpectedPageException;
import io.legohunter.bricklink.webgateway.session.SessionManager;
import io.legohunter.bricklink.webgateway.session.SessionState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Downloads BrickLink's catalog files with the signed-in session, for the scheduled catalog refresh of
 * lego-data-ingress. BrickLink offers these downloads on its Catalog Download page to a signed-in member only.
 *
 * <p>A download reads BrickLink and changes nothing, so the stockroom guard does not apply. It runs on the
 * browser thread like every other operation, so it never runs beside a lot change.
 */
@Service
public class CatalogDownloadService {

    private static final Logger log = LoggerFactory.getLogger(CatalogDownloadService.class);

    private final SessionManager sessions;
    private final OperationQueue queue;
    private final CatalogDownloadClient client;

    public CatalogDownloadService(SessionManager sessions, OperationQueue queue, CatalogDownloadClient client) {
        this.sessions = sessions;
        this.queue = queue;
        this.client = client;
    }

    public String items(String itemType) {
        String xml = download(() -> client.items(itemType));
        log.info("Catalog items of type {} downloaded ({} characters)", itemType, xml.length());
        return xml;
    }

    public String categories() {
        String xml = download(client::categories);
        log.info("Catalog categories downloaded ({} characters)", xml.length());
        return xml;
    }

    /**
     * Runs on the browser thread. If BrickLink answers with something unexpected, the session is probed
     * afterwards, so a lost session shows up as SIGNED_OUT for the next caller.
     */
    private String download(Supplier<String> operation) {
        SessionState state = sessions.snapshot().state();
        if (state != SessionState.SIGNED_IN) {
            throw new SessionUnavailableException(state);
        }
        try {
            return queue.run(operation);
        } catch (UnexpectedPageException | BrowserException e) {
            try {
                sessions.probe();
            } catch (RuntimeException probeFailure) {
                log.warn("Probe after a failed catalog download did not run: {}",
                        probeFailure.getClass().getSimpleName());
            }
            throw e;
        }
    }
}
