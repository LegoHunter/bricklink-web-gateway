package io.legohunter.bricklink.webgateway.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.legohunter.bricklink.webgateway.browser.BrowserSession;
import io.legohunter.bricklink.webgateway.browser.BrowserSession.FetchResult;
import io.legohunter.bricklink.webgateway.browser.FakeBrowserSession;
import io.legohunter.bricklink.webgateway.lot.StockroomReader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/** The for-sale endpoints against a fake browser standing in for BrickLink's for-sale call. */
@SpringBootTest(properties = {
        "bricklink.web-gateway.keep-alive.enabled=false",
        "bricklink.web-gateway.min-request-gap=0s",
        "bricklink.web-gateway.for-sale.min-gap=0s",
        "bricklink.web-gateway.for-sale.max-gap=0s",
        "bricklink.web-gateway.admin-token=test-admin-token",
        "bricklink.web-gateway.caller-token=test-caller-token",
        "bricklink.web-gateway.guard.stockroom-id=C"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ForSaleControllerTest {

    private static final String CALLER = "Bearer test-caller-token";
    private static final String PATH = "/catalog/items/378/for-sale";
    private static final String CALL = "https://www.bricklink.com/ajax/clone/catalogifs.ajax";

    @TestConfiguration
    static class Fakes {
        @Bean
        @Primary
        FakeBrowserSession fakeBrowserSession() {
            return new FakeBrowserSession();
        }

        /** No for-sale read may ask the stockroom guard: it changes no lot. */
        @Bean
        @Primary
        StockroomReader failingStockroomReader() {
            return lotId -> {
                throw new AssertionError("a for-sale read asked the stockroom guard about lot " + lotId);
            };
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private BrowserSession browserBean;

    private FakeBrowserSession browser;

    @BeforeEach
    void signedIn() throws Exception {
        browser = (FakeBrowserSession) browserBean;
        mvc.perform(post("/session/probe").header("Authorization", CALLER)).andExpect(status().isOk());
    }

    @Test
    void theReadNeedsTheCallerToken() throws Exception {
        mvc.perform(get(PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("CALLER_TOKEN_REQUIRED"));

        assertThat(browser.forSaleUrls).isEmpty();
    }

    @Test
    void aPageIsAskedAsTheCatalogAsksItAndAnsweredAsBrickLinkSentIt() throws Exception {
        mvc.perform(get(PATH).param("color", "11").param("condition", "n").param("shipsTo", "us").param("page", "3")
                        .header("Authorization", CALLER))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(browser.forSaleBody));

        assertThat(browser.forSaleUrls)
                .containsExactly(CALL + "?itemid=378&color=11&cond=N&ss=US&rpp=500&iconly=0&pi=3");
    }

    @Test
    void filtersLeftOutAreNotSentAndThePageIsTheFirst() throws Exception {
        mvc.perform(get(PATH).header("Authorization", CALLER)).andExpect(status().isOk());

        assertThat(browser.forSaleUrls).containsExactly(CALL + "?itemid=378&rpp=500&iconly=0&pi=1");
    }

    @Test
    void anItemWithNoLotsForSaleIsAnEmptyListNotAnError() throws Exception {
        browser.forSaleBody = "{\"total_count\":0,\"list\":[],\"returnCode\":0,\"returnMessage\":\"OK\"}";

        mvc.perform(get(PATH).header("Authorization", CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_count").value(0));
    }

    @Test
    void aRefusalIsReportedAsOneAndSuspendsTheReads() throws Exception {
        browser.forSaleStatus = 403;

        mvc.perform(get(PATH).header("Authorization", CALLER))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("FOR_SALE_REFUSED"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("HTTP 403")));

        // BrickLink answers again, but the gateway does not ask it.
        browser.forSaleStatus = 200;
        mvc.perform(get(PATH).header("Authorization", CALLER))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("FOR_SALE_SUSPENDED"));
        mvc.perform(get(PATH).header("Authorization", CALLER))
                .andExpect(status().isServiceUnavailable());

        assertThat(browser.forSaleUrls).hasSize(1);
        mvc.perform(get("/catalog/for-sale/status"))
                .andExpect(jsonPath("$.readsRefused").value(1))
                .andExpect(jsonPath("$.lastHttpStatus").value(403))
                .andExpect(jsonPath("$.suspendedUntil").isNotEmpty());
    }

    @Test
    void theStatusIsOpenCountsTheReadsAndDoesNotAskBrickLink() throws Exception {
        mvc.perform(get(PATH).header("Authorization", CALLER)).andExpect(status().isOk());
        mvc.perform(get(PATH).param("page", "2").header("Authorization", CALLER)).andExpect(status().isOk());

        mvc.perform(get("/catalog/for-sale/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readsAnswered").value(2))
                .andExpect(jsonPath("$.readsRefused").value(0))
                .andExpect(jsonPath("$.lastHttpStatus").value(200))
                .andExpect(jsonPath("$.suspendedUntil").isEmpty())
                .andExpect(jsonPath("$.minGapSeconds").value(0.0));

        assertThat(browser.forSaleUrls).hasSize(2);
    }

    @Test
    void anAnswerWithoutAForSaleListIsAnUnexpectedPageAndDoesNotSuspend() throws Exception {
        browser.forSaleBody = "{\"returnCode\":-1,\"returnMessage\":\"Invalid request!\"}";
        mvc.perform(get(PATH).header("Authorization", CALLER))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("UNEXPECTED_PAGE"));

        browser.forSaleBody = "<html>please verify you are human</html>";
        mvc.perform(get(PATH).header("Authorization", CALLER))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("UNEXPECTED_PAGE"));

        mvc.perform(get("/catalog/for-sale/status")).andExpect(jsonPath("$.suspendedUntil").isEmpty());
    }

    @Test
    void aSessionThatIsNotSignedInStopsTheReadBeforeBrickLinkIsAsked() throws Exception {
        browser.nextResult = new FetchResult(200, "https://identity.lego.com/en-US/login");
        mvc.perform(post("/session/probe").header("Authorization", CALLER)).andExpect(status().isOk());

        mvc.perform(get(PATH).header("Authorization", CALLER))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SESSION_SIGNED_OUT"));

        assertThat(browser.forSaleUrls).isEmpty();
    }

    @Test
    void aRequestThatMakesNoSenseIsRefusedBeforeBrickLinkIsAsked() throws Exception {
        mvc.perform(get("/catalog/items/0/for-sale").header("Authorization", CALLER)).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).param("condition", "X").header("Authorization", CALLER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get(PATH).param("shipsTo", "USA").header("Authorization", CALLER)).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).param("page", "0").header("Authorization", CALLER)).andExpect(status().isBadRequest());
        mvc.perform(get(PATH).param("color", "-1").header("Authorization", CALLER)).andExpect(status().isBadRequest());

        assertThat(browser.forSaleUrls).isEmpty();
    }
}
