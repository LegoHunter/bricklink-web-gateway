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
 * The wanted-list items endpoint and the wanted-list stores endpoint against a fake browser standing
 * in for the calls of BrickLink's "Buy" page, and the budget they share with the other paced reads.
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
class WantedListControllerTest {

    private static final String CALLER = "Bearer test-caller-token";
    private static final String ITEMS = "/wanted/lists/17760711/items";
    private static final String STORES = "/wanted/stores";
    private static final String WHOLE_LIST = "{\"wantedListIds\":[17760711]}";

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
                throw new AssertionError("a wanted-list read asked the stockroom guard about lot " + lotId);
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

    private static MockHttpServletRequestBuilder items() {
        return get(ITEMS).header("Authorization", CALLER);
    }

    private static MockHttpServletRequestBuilder stores(String body) {
        return post(STORES).contentType(MediaType.APPLICATION_JSON).content(body).header("Authorization", CALLER);
    }

    @Test
    void bothReadsNeedTheCallerToken() throws Exception {
        mvc.perform(get(ITEMS)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("CALLER_TOKEN_REQUIRED"));
        mvc.perform(post(STORES).contentType(MediaType.APPLICATION_JSON).content(WHOLE_LIST))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("CALLER_TOKEN_REQUIRED"));

        assertThat(browser.wantedListUrls).isEmpty();
        assertThat(browser.wantedStoresForms).isEmpty();
    }

    @Test
    void theItemsOfAWantedListAreAskedByItsNumberAndAnsweredAsBrickLinkSentThem() throws Exception {
        mvc.perform(items())
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(browser.wantedListBody));

        assertThat(browser.wantedListUrls).hasSize(1);
        assertThat(browser.wantedListUrls.get(0))
                .endsWith("/ajax/renovate/wanted/getWantedListItems.ajax?idWantedMore=17760711");
    }

    @Test
    void theStoresAreAskedAsTheBuyPageAsksWhenItOpens() throws Exception {
        mvc.perform(stores("{\"wantedListIds\":[17760711],\"wantedItemIds\":[1810779756,1810779757],"
                        + "\"excludeOverPrice\":true}"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(browser.wantedStoresBody));

        assertThat(browser.wantedStoresForms).hasSize(1);
        // The page's own fields, in its order, with its comma before the first id: stores anywhere, in
        // any currency, without disliked stores and without stores that do not ship to the account.
        assertThat(browser.wantedStoresForms.get(0).entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toList())
                .containsExactly("location_type=0", "use_currency_filter=false", "instant_pmt_only=false",
                        "exclude_disliked=true", "exclude_donotship=true", "exclude_lot_belowqty=false",
                        "exclude_lot_overprice=true", "listWantedList=,17760711",
                        "listWantedItems=,1810779756,1810779757", "listWantedItemsMandatory=");
        assertThat(browser.calls).contains("postForm /ajax/renovate/wanted/getStoreResult.ajax");
    }

    @Test
    void aListNoStoreHasAnythingForIsAnAnswerNotAnError() throws Exception {
        browser.wantedStoresBody = "{\"stores\":[],\"wantedItems\":[],\"returnCode\":0}";
        mvc.perform(stores(WHOLE_LIST)).andExpect(status().isOk()).andExpect(jsonPath("$.stores").isEmpty());

        browser.wantedListBody = "{\"wantedItems\":[],\"returnCode\":0}";
        mvc.perform(items()).andExpect(status().isOk()).andExpect(jsonPath("$.wantedItems").isEmpty());
    }

    @Test
    void aRefusalOfEitherReadSuspendsEveryPacedRead() throws Exception {
        browser.wantedStoresStatus = 403;

        mvc.perform(stores(WHOLE_LIST))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("FOR_SALE_REFUSED"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("HTTP 403")));

        // BrickLink answers again, but the gateway asks it nothing.
        browser.wantedStoresStatus = 200;
        mvc.perform(stores(WHOLE_LIST)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("FOR_SALE_SUSPENDED"));
        mvc.perform(items()).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("FOR_SALE_SUSPENDED"));

        assertThat(browser.wantedStoresForms).hasSize(1);
        assertThat(browser.wantedListUrls).isEmpty();
    }

    @Test
    void aRefusedItemsReadSuspendsToo() throws Exception {
        browser.wantedListStatus = 429;

        mvc.perform(items()).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("FOR_SALE_REFUSED"));
        mvc.perform(stores(WHOLE_LIST)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("FOR_SALE_SUSPENDED"));

        assertThat(browser.wantedStoresForms).isEmpty();
    }

    @Test
    void theReadsSpendTheSharedBudget() throws Exception {
        mvc.perform(items()).andExpect(status().isOk());
        mvc.perform(stores(WHOLE_LIST)).andExpect(status().isOk());
        mvc.perform(items()).andExpect(status().isOk());

        mvc.perform(stores(WHOLE_LIST)).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("FOR_SALE_BUDGET_SPENT"));
        mvc.perform(items()).andExpect(status().isTooManyRequests());

        assertThat(browser.wantedListUrls).hasSize(2);
        assertThat(browser.wantedStoresForms).hasSize(1);
        mvc.perform(get("/catalog/for-sale/status")).andExpect(jsonPath("$.readsInWindow").value(3));
    }

    @Test
    void anAnswerWithoutItsListIsAnUnexpectedPageAndDoesNotSuspend() throws Exception {
        browser.wantedStoresBody = "{\"returnCode\":-1,\"returnMessage\":\"Invalid request!\"}";
        mvc.perform(stores(WHOLE_LIST)).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("UNEXPECTED_PAGE"));

        browser.wantedListBody = "{\"returnCode\":0}";
        mvc.perform(items()).andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("UNEXPECTED_PAGE"));

        mvc.perform(get("/catalog/for-sale/status")).andExpect(jsonPath("$.suspendedUntil").isEmpty());
    }

    @Test
    void aSessionThatIsNotSignedInStopsTheReadsBeforeBrickLinkIsAsked() throws Exception {
        browser.nextResult = new FetchResult(200, "https://identity.lego.com/en-US/login");
        mvc.perform(post("/session/probe").header("Authorization", CALLER)).andExpect(status().isOk());

        mvc.perform(items()).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SESSION_SIGNED_OUT"));
        mvc.perform(stores(WHOLE_LIST)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SESSION_SIGNED_OUT"));

        assertThat(browser.wantedListUrls).isEmpty();
        assertThat(browser.wantedStoresForms).isEmpty();
    }

    @Test
    void aRequestThatMakesNoSenseIsRefusedBeforeBrickLinkIsAsked() throws Exception {
        String tooManyItems = LongStream.rangeClosed(1, WantedStoreController.MAX_ITEMS + 1).mapToObj(Long::toString)
                .collect(Collectors.joining(",", "{\"wantedItemIds\":[", "]}"));
        String tooManyLists = LongStream.rangeClosed(1, WantedListController.MAX_LISTS + 1).mapToObj(Long::toString)
                .collect(Collectors.joining(",", "{\"wantedListIds\":[", "]}"));
        for (String body : List.of("{}", "{\"wantedListIds\":[],\"wantedItemIds\":[]}", "{\"wantedListIds\":[7,7]}",
                "{\"wantedListIds\":[0]}", "{\"wantedItemIds\":[null]}", "{\"wantedListIds\":[5],\"wantedItemIds\":[-1]}",
                tooManyItems, tooManyLists)) {
            mvc.perform(stores(body)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        mvc.perform(get("/wanted/lists/0/items").header("Authorization", CALLER)).andExpect(status().isBadRequest());

        assertThat(browser.wantedListUrls).isEmpty();
        assertThat(browser.wantedStoresForms).isEmpty();
    }
}
