package io.legohunter.bricklink.webgateway.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.legohunter.bricklink.webgateway.browser.BrowserSession;
import io.legohunter.bricklink.webgateway.browser.BrowserSession.FetchResult;
import io.legohunter.bricklink.webgateway.browser.FakeBrowserSession;
import io.legohunter.bricklink.webgateway.browser.FakeBrowserSession.FakeStoreLot;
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

/** The store endpoint against a fake browser standing in for a seller's store on BrickLink. */
@SpringBootTest(properties = {
        "bricklink.web-gateway.keep-alive.enabled=false",
        "bricklink.web-gateway.min-request-gap=0s",
        "bricklink.web-gateway.admin-token=test-admin-token",
        "bricklink.web-gateway.caller-token=test-caller-token",
        "bricklink.web-gateway.guard.stockroom-id=C"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class StoreControllerTest {

    private static final String CALLER = "Bearer test-caller-token";
    private static final long LOT = 499420907L;
    private static final String PATH = "/stores/superbrickster/lots/" + LOT + "/extended-description";

    @TestConfiguration
    static class Fakes {
        @Bean
        @Primary
        FakeBrowserSession fakeBrowserSession() {
            return new FakeBrowserSession();
        }

        /** A read of another seller's lot may not ask the stockroom guard: it changes no lot. */
        @Bean
        @Primary
        StockroomReader failingStockroomReader() {
            return lotId -> {
                throw new AssertionError("a store read asked the stockroom guard about lot " + lotId);
            };
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private BrowserSession browserBean;

    private FakeBrowserSession browser;

    @BeforeEach
    void aStoreWithOneLot() {
        browser = (FakeBrowserSession) browserBean;
        browser.storeLots.put(LOT, new FakeStoreLot("superbrickster", 496779L,
                "Missing motorcycle assemblies;\nIncludes substitute pcs &amp; a \u2705"));
    }

    @Test
    void theReadNeedsTheCallerToken() throws Exception {
        mvc.perform(get(PATH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("CALLER_TOKEN_REQUIRED"));

        assertThat(browser.calls).isEmpty();
    }

    @Test
    void theTextIsReadFromTheStorePageAndItsItemDetailCall() throws Exception {
        mvc.perform(get(PATH).header("Authorization", CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerUsername").value("superbrickster"))
                .andExpect(jsonPath("$.lotId").value(LOT))
                .andExpect(jsonPath("$.extendedDescription")
                        .value("Missing motorcycle assemblies;\nIncludes substitute pcs &amp; a \u2705"));

        // The store page gives the store id; the item detail call needs it. Nothing else is asked.
        assertThat(browser.calls).containsExactly("get https://store.bricklink.com/superbrickster",
                "get https://store.bricklink.com/ajax/clone/store/item.ajax");
    }

    @Test
    void theSellerNameIsMatchedWithoutRegardToCase() throws Exception {
        mvc.perform(get("/stores/SuperBrickster/lots/" + LOT + "/extended-description").header("Authorization", CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extendedDescription").isNotEmpty());
    }

    @Test
    void aLotWithNoExtendedDescriptionAnswersAnEmptyText() throws Exception {
        browser.storeLots.put(LOT, new FakeStoreLot("superbrickster", 496779L, null));

        mvc.perform(get(PATH).header("Authorization", CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extendedDescription").value(""));
    }

    @Test
    void aLotTheStoreDoesNotHaveIsNotFound() throws Exception {
        mvc.perform(get("/stores/superbrickster/lots/12345/extended-description").header("Authorization", CALLER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STORE_LOT_NOT_FOUND"));
    }

    @Test
    void aPageThatIsNotTheSellersStoreIsAnUnexpectedPage() throws Exception {
        mvc.perform(get("/stores/nobody/lots/" + LOT + "/extended-description").header("Authorization", CALLER))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("UNEXPECTED_PAGE"));

        // Without a store id the item detail call is not made.
        assertThat(browser.calls).containsExactly("get https://store.bricklink.com/nobody");
    }

    @Test
    void anUnansweredFirewallChallengeIsAnUnexpectedPage() throws Exception {
        browser.storeAnswersChallengeOnly = true;

        mvc.perform(get(PATH).header("Authorization", CALLER))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("UNEXPECTED_PAGE"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("HTTP 202")));
    }

    @Test
    void aSellerNameThatIsNotABrickLinkUserNameIsRefusedBeforeBrickLinkIsAsked() throws Exception {
        mvc.perform(get("/stores/not~a!name/lots/" + LOT + "/extended-description").header("Authorization", CALLER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/stores/superbrickster/lots/0/extended-description").header("Authorization", CALLER))
                .andExpect(status().isBadRequest());

        assertThat(browser.calls).isEmpty();
    }

    @Test
    void theReadDoesNotDependOnTheSignedInSession() throws Exception {
        browser.nextResult = new FetchResult(200, "https://identity.lego.com/en-US/login");
        mvc.perform(post("/session/probe").header("Authorization", CALLER)).andExpect(status().isOk());

        mvc.perform(get(PATH).header("Authorization", CALLER))
                .andExpect(status().isOk());
    }
}
