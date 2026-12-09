package io.legohunter.bricklink.webgateway.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;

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

/** The catalog download endpoint against a fake browser standing in for BrickLink's Catalog Download page. */
@SpringBootTest(properties = {
        "bricklink.web-gateway.keep-alive.enabled=false",
        "bricklink.web-gateway.min-request-gap=0s",
        "bricklink.web-gateway.admin-token=test-admin-token",
        "bricklink.web-gateway.caller-token=test-caller-token",
        "bricklink.web-gateway.guard.stockroom-id=C"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class CatalogControllerTest {

    private static final String CALLER = "Bearer test-caller-token";

    @TestConfiguration
    static class Fakes {
        @Bean
        @Primary
        FakeBrowserSession fakeBrowserSession() {
            return new FakeBrowserSession();
        }

        /** No download may ask the stockroom guard: it changes no lot. */
        @Bean
        @Primary
        StockroomReader failingStockroomReader() {
            return lotId -> {
                throw new AssertionError("a catalog download asked the stockroom guard about lot " + lotId);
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
    void theDownloadNeedsTheCallerToken() throws Exception {
        mvc.perform(get("/catalog/download").param("view", "CATEGORIES"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("CALLER_TOKEN_REQUIRED"));

        assertThat(browser.catalogForms).isEmpty();
    }

    @Test
    void itemsArePostedAsTheDownloadPagePostsThemAndAnsweredAsXml() throws Exception {
        byte[] body = mvc.perform(get("/catalog/download").param("view", "ITEMS").param("itemType", "g")
                        .header("Authorization", CALLER))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/xml"))
                .andReturn().getResponse().getContentAsByteArray();

        // The form the owner's browser sent on 2026-12-03, with the item type asked for.
        assertThat(browser.catalogForms).containsExactly(Map.of(
                "viewType", "0", "itemType", "G", "selYear", "Y", "selWeight", "Y", "selDim", "Y",
                "itemTypeInv", "S", "itemNo", "", "downloadType", "X"));
        assertThat(browser.calls).contains("postForm /catalogDownload.asp");
        String xml = new String(body, StandardCharsets.UTF_8);
        assertThat(xml).startsWith("<?xml").endsWith("</CATALOG>");
        // Danish letters and BrickLink's doubly escaped entities arrive as they were sent.
        assertThat(xml).contains("<ITEMTYPE>G</ITEMTYPE>", "Færge &amp;#40;Ferry&amp;#41;");
    }

    @Test
    void categoriesArePostedAsTheDownloadPagePostsThem() throws Exception {
        mvc.perform(get("/catalog/download").param("view", "categories").header("Authorization", CALLER))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("<CATEGORYNAME>(Other)</CATEGORYNAME>")));

        assertThat(browser.catalogForms).containsExactly(Map.of(
                "itemType", "S", "viewType", "2", "itemTypeInv", "S", "itemNo", "", "downloadType", "X"));
    }

    @Test
    void aWrongRequestIsRefusedBeforeBrickLinkIsAsked() throws Exception {
        mvc.perform(get("/catalog/download").param("view", "ITEMS").header("Authorization", CALLER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/catalog/download").param("view", "ITEMS").param("itemType", "X")
                        .header("Authorization", CALLER))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/catalog/download").param("view", "COLORS").header("Authorization", CALLER))
                .andExpect(status().isBadRequest());

        assertThat(browser.catalogForms).isEmpty();
    }

    @Test
    void aSignedOutSessionAnswers503WithoutAskingBrickLink() throws Exception {
        browser.nextResult = new FetchResult(200, "https://identity.lego.com/en-US/login");
        mvc.perform(post("/session/probe").header("Authorization", CALLER)).andExpect(status().isOk());

        mvc.perform(get("/catalog/download").param("view", "CATEGORIES").header("Authorization", CALLER))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SESSION_SIGNED_OUT"));

        assertThat(browser.catalogForms).isEmpty();
    }

    @Test
    void aSignInPageInPlaceOfTheFileIsAnUnexpectedPageAndTheSessionIsProbed() throws Exception {
        browser.lotPagesSignedOut = true;
        int fetchesBefore = browser.fetches;

        mvc.perform(get("/catalog/download").param("view", "ITEMS").param("itemType", "S")
                        .header("Authorization", CALLER))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("UNEXPECTED_PAGE"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("SECRET"))));

        assertThat(browser.fetches).isGreaterThan(fetchesBefore);
    }

    @Test
    void aPageOrACutFileInPlaceOfTheCatalogIsAnUnexpectedPage() throws Exception {
        browser.catalogBody = "<html><body>Catalog Download</body></html>";
        mvc.perform(get("/catalog/download").param("view", "CATEGORIES").header("Authorization", CALLER))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("UNEXPECTED_PAGE"));

        browser.catalogBody = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<CATALOG>\n   <ITEM>\n      <CATEGORY>143</CAT";
        mvc.perform(get("/catalog/download").param("view", "CATEGORIES").header("Authorization", CALLER))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("UNEXPECTED_PAGE"));
    }
}
