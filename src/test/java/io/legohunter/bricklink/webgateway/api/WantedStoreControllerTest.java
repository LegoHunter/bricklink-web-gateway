package io.legohunter.bricklink.webgateway.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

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
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The wanted-list store endpoint against a fake browser standing in for BrickLink's "Buy" page call,
 * and the budget it shares with the for-sale read.
 */
@SpringBootTest(properties = {
        "bricklink.web-gateway.keep-alive.enabled=false",
        "bricklink.web-gateway.min-request-gap=0s",
        "bricklink.web-gateway.for-sale.min-gap=0s",
        "bricklink.web-gateway.for-sale.max-gap=0s",
        "bricklink.web-gateway.for-sale.budget=3",
        "bricklink.web-gateway.admin-token=test-admin-token",
        "bricklink.web-gateway.caller-token=test-caller-token",
        "bricklink.web-gateway.guard.stockroom-id=C"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class WantedStoreControllerTest {

    private static final String CALLER = "Bearer test-caller-token";
    private static final String PATH = "/wanted/stores/1177319/items";
    private static final String FOR_SALE = "/catalog/items/378/for-sale";
    private static final String BODY = "{\"wantedItemIds\":[1810779756,1810779757,1810779758]}";

    @TestConfiguration
    static class Fakes {
        @Bean
        @Primary
        FakeBrowserSession fakeBrowserSession() {
            return new FakeBrowserSession();
        }

        /** No paced read may ask the stockroom guard: it changes no lot. */
        @Bean
        @Primary
        StockroomReader failingStockroomReader() {
            return lotId -> {
                throw new AssertionError("a wanted-list store read asked the stockroom guard about lot " + lotId);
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

    private static MockHttpServletRequestBuilder read(String body) {
        return post(PATH).contentType(MediaType.APPLICATION_JSON).content(body).header("Authorization", CALLER);
    }

    @Test
    void theReadNeedsTheCallerToken() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("CALLER_TOKEN_REQUIRED"));

        assertThat(browser.wantedStoreForms).isEmpty();
    }

    @Test
    void theStoreIsAskedAsTheBuyPageAsksItAndAnsweredAsBrickLinkSentIt() throws Exception {
        mvc.perform(read(BODY))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(browser.wantedStoreBody));

        assertThat(browser.wantedStoreForms).hasSize(1);
        // The page's own fields, in its order, with its comma before the first id.
        assertThat(browser.wantedStoreForms.get(0).entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toList())
                .containsExactly("listWantedList=", "listWantedItems=,1810779756,1810779757,1810779758",
                        "listWantedItemsMandatory=", "idStore=1177319", "exclude_lot_belowqty=false",
                        "exclude_lot_overprice=false");
        assertThat(browser.calls).contains("postForm /ajax/renovate/wanted/getStoreItems.ajax");
    }

    @Test
    void theTwoExclusionsAreSentWhenAsked() throws Exception {
        mvc.perform(read("{\"wantedItemIds\":[5],\"excludeBelowQuantity\":true,\"excludeOverPrice\":true}"))
                .andExpect(status().isOk());

        assertThat(browser.wantedStoreForms.get(0)).containsEntry("exclude_lot_belowqty", "true")
                .containsEntry("exclude_lot_overprice", "true");
    }

    @Test
    void aStoreThatHasNoneOfTheItemsIsAnAnswerNotAnError() throws Exception {
        browser.wantedStoreBody = "{\"result\":{\"missing_items\":[{\"idItem\":1}],\"stores\":[]},\"returnCode\":0}";

        mvc.perform(read(BODY)).andExpect(status().isOk()).andExpect(jsonPath("$.result.stores").isEmpty());
    }

    @Test
    void aRefusalSuspendsTheForSaleReadToo() throws Exception {
        browser.wantedStoreStatus = 403;

        mvc.perform(read(BODY))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("FOR_SALE_REFUSED"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("HTTP 403")));

        // BrickLink answers again, but the gateway asks it neither read.
        browser.wantedStoreStatus = 200;
        mvc.perform(read(BODY)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("FOR_SALE_SUSPENDED"));
        mvc.perform(get(FOR_SALE).header("Authorization", CALLER)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("FOR_SALE_SUSPENDED"));

        assertThat(browser.wantedStoreForms).hasSize(1);
        assertThat(browser.forSaleUrls).isEmpty();
    }

    @Test
    void bothReadsSpendOneBudgetAndASpentBudgetStopsThemBeforeBrickLinkIsAsked() throws Exception {
        mvc.perform(read(BODY)).andExpect(status().isOk());
        mvc.perform(get(FOR_SALE).header("Authorization", CALLER)).andExpect(status().isOk());
        mvc.perform(read(BODY)).andExpect(status().isOk());

        mvc.perform(read(BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("FOR_SALE_BUDGET_SPENT"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("3 reads in 24 hours")));
        mvc.perform(get(FOR_SALE).header("Authorization", CALLER)).andExpect(status().isTooManyRequests());

        assertThat(browser.wantedStoreForms).hasSize(2);
        assertThat(browser.forSaleUrls).hasSize(1);
        mvc.perform(get("/catalog/for-sale/status"))
                .andExpect(jsonPath("$.budget").value(3))
                .andExpect(jsonPath("$.budgetWindowHours").value(24.0))
                .andExpect(jsonPath("$.readsInWindow").value(3))
                .andExpect(jsonPath("$.budgetSpentUntil").isNotEmpty())
                .andExpect(jsonPath("$.suspendedUntil").isEmpty());
    }

    @Test
    void anAnswerWithoutTheStoresLotsIsAnUnexpectedPageAndDoesNotSuspend() throws Exception {
        browser.wantedStoreBody = "{\"returnCode\":-1,\"returnMessage\":\"Invalid request!\"}";
        mvc.perform(read(BODY))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("UNEXPECTED_PAGE"));

        browser.wantedStoreBody = "{\"result\":{\"stores\":[]},\"returnCode\":0}";
        mvc.perform(read(BODY)).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("UNEXPECTED_PAGE"));

        mvc.perform(get("/catalog/for-sale/status")).andExpect(jsonPath("$.suspendedUntil").isEmpty());
    }

    @Test
    void aSessionThatIsNotSignedInStopsTheReadBeforeBrickLinkIsAsked() throws Exception {
        browser.nextResult = new FetchResult(200, "https://identity.lego.com/en-US/login");
        mvc.perform(post("/session/probe").header("Authorization", CALLER)).andExpect(status().isOk());

        mvc.perform(read(BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SESSION_SIGNED_OUT"));

        assertThat(browser.wantedStoreForms).isEmpty();
    }

    @Test
    void aRequestThatMakesNoSenseIsRefusedBeforeBrickLinkIsAsked() throws Exception {
        String tooMany = LongStream.rangeClosed(1, WantedStoreController.MAX_ITEMS + 1).mapToObj(Long::toString)
                .collect(Collectors.joining(",", "{\"wantedItemIds\":[", "]}"));
        for (String body : List.of("{}", "{\"wantedItemIds\":[]}", "{\"wantedItemIds\":[7,7]}", "{\"wantedItemIds\":[0]}",
                "{\"wantedItemIds\":[null]}", tooMany)) {
            mvc.perform(read(body)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        mvc.perform(post("/wanted/stores/0/items").contentType(MediaType.APPLICATION_JSON).content(BODY)
                .header("Authorization", CALLER)).andExpect(status().isBadRequest());

        assertThat(browser.wantedStoreForms).isEmpty();
    }
}
