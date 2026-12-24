package com.rebates;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Runs the whole app on a real MySQL database that is separate from the one the app normally uses. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {"rebates.password=", "spring.datasource.url=" + AppTest.DATABASE,
        // The live database runs on UTC, so the tests do too, wherever they run.
        "spring.datasource.hikari.connection-init-sql=SET time_zone = '+00:00'"})
@AutoConfigureMockMvc
class AppTest {
    static final String DATABASE = "${TEST_DB_URL:jdbc:mysql://localhost:3306/rebates_test?createDatabaseIfNotExist=true}";
    private static final String HEADER = "sale_ref,sold_on,product,customer,quantity,unit_price\n";
    private static final int ASHA = 1;
    private static final int METRO = 2;

    @Autowired MockMvc web;
    @Autowired JdbcClient db;
    @Autowired DataSource source;
    @LocalServerPort int port;

    @BeforeEach
    void freshDemoData() {
        for (String table : List.of("sales", "agreement_history", "rebate_levels", "agreement_products", "agreements", "products", "customers")) {
            db.sql("DELETE FROM " + table).update();
        }
        new ResourceDatabasePopulator(new ClassPathResource("demo.sql")).execute(source);
    }

    private ResultActions importCsv(String csv) throws Exception {
        return web.perform(post("/api/sales").contentType("text/csv").content(csv));
    }

    private ResultActions move(long id, String action, String note) throws Exception {
        return web.perform(post("/api/agreements/{id}/{action}", id, action).contentType(APPLICATION_JSON)
                .content("{\"note\": \"" + note + "\"}"));
    }

    private void approve(long id) throws Exception {
        move(id, "submit", "").andExpect(status().isOk());
        move(id, "approve", "").andExpect(status().isOk());
    }

    private static String agreement(String changes) {
        String json = """
                {"name": "Test", "customerId": 1, "productIds": [1], "startDate": "2026-01-01", "endDate": "2026-12-31",
                 "rule": "top-rate", "levels": [{"from": 0, "percent": 5}]}""";
        for (String change : changes.split(";")) {
            String[] parts = change.split("=", 2);
            if (parts.length == 2) json = json.replaceFirst("\"" + parts[0] + "\": (\\[.*?]|\"[^\"]*\"|\\d+)", "\"" + parts[0] + "\": " + parts[1]);
        }
        return json;
    }

    private ResultActions create(String changes) throws Exception {
        return web.perform(post("/api/agreements").contentType(APPLICATION_JSON).content(agreement(changes)));
    }

    @Test
    void fromSalesFileToRebateReport() throws Exception {
        String csv = Files.readString(Path.of("samples/sales.csv"));
        importCsv(csv).andExpect(status().isOk())
                .andExpect(jsonPath("$.imported").value(7)).andExpect(jsonPath("$.alreadyStored").value(0))
                .andExpect(jsonPath("$.badRows", hasSize(3)))
                .andExpect(jsonPath("$.badRows[0].line").value(9))
                .andExpect(jsonPath("$.badRows[0].reason").value("Unknown product Legacy ERP Licence"))
                .andExpect(jsonPath("$.badRows[1].line").value(10))
                .andExpect(jsonPath("$.badRows[1].reason").value("sold_on must be a date like 2026-12-31, not 31-10-2026"))
                .andExpect(jsonPath("$.badRows[2].line").value(11))
                .andExpect(jsonPath("$.badRows[2].reason").value("quantity must be a whole number above 0, not ten"));
        importCsv(csv).andExpect(jsonPath("$.imported").value(0)).andExpect(jsonPath("$.alreadyStored").value(7));

        // Nothing is owed until an agreement is approved.
        web.perform(get("/api/report")).andExpect(jsonPath("$.agreements", hasSize(0)))
                .andExpect(jsonPath("$.customers[0].rebate").value(0.0));
        approve(ASHA);
        approve(METRO);

        // The same ₹12,00,000 of sales: ₹36,000 at the top rate, ₹16,000 with each rate on its own part.
        web.perform(get("/api/report")).andExpect(status().isOk())
                .andExpect(jsonPath("$.customers", hasSize(3)))
                .andExpect(jsonPath("$.total.rebate").value(52000.0))
                .andExpect(jsonPath("$.total.profitLeft").value(786000.0))
                .andExpect(jsonPath("$.customers[0].customer").value("Asha Infotech"))
                .andExpect(jsonPath("$.customers[0].sales").value(1200000.0))
                .andExpect(jsonPath("$.customers[0].profit").value(410000.0))
                .andExpect(jsonPath("$.customers[0].rebate").value(36000.0))
                .andExpect(jsonPath("$.customers[0].profitLeft").value(374000.0))
                .andExpect(jsonPath("$.customers[0].marginPercent").value(34.17))
                .andExpect(jsonPath("$.customers[0].marginLeftPercent").value(31.17))
                .andExpect(jsonPath("$.customers[1].customer").value("Metro Systems"))
                .andExpect(jsonPath("$.customers[1].rebate").value(16000.0))
                .andExpect(jsonPath("$.customers[1].profitLeft").value(394000.0))
                .andExpect(jsonPath("$.customers[1].marginLeftPercent").value(32.83))
                .andExpect(jsonPath("$.customers[2].customer").value("Ravi Computers"))
                .andExpect(jsonPath("$.customers[2].rebate").value(0.0));
        web.perform(get("/report")).andExpect(content().string(containsString("₹36,000.00")))
                .andExpect(content().string(containsString("₹16,000.00")))
                .andExpect(content().string(containsString("34.17% → 31.17%")));
    }

    @Test
    void countsOnlyTheAgreementsOwnSales() throws Exception {
        importCsv(HEADER + """
                A,2025-12-31,CRM Pro Licence,Asha Infotech,1,1000000
                B,2026-01-01,CRM Pro Licence,Asha Infotech,1,300000
                C,2026-12-31,CRM Pro Licence,Asha Infotech,1,300000
                D,2027-01-01,CRM Pro Licence,Asha Infotech,1,1000000
                E,2026-06-01,Wi-Fi Router,Asha Infotech,1,1000000
                F,2026-06-01,CRM Pro Licence,Ravi Computers,1,1000000
                """).andExpect(jsonPath("$.imported").value(6));
        approve(ASHA);
        web.perform(get("/api/report")).andExpect(jsonPath("$.agreements[0].sales").value(600000.0))
                .andExpect(jsonPath("$.agreements[0].rebate").value(12000.0));
    }

    @Test
    void showsHowFarSalesAreThroughTheLevels() throws Exception {
        importCsv(HEADER + "A,2026-06-01,CRM Pro Licence,Asha Infotech,1,750000\n");
        web.perform(get("/agreements/1")).andExpect(content().string(containsString("width: 100%")))
                .andExpect(content().string(containsString("width: 50%"))).andExpect(content().string(containsString("width: 0%")))
                .andExpect(content().string(containsString("3% starts above ₹10,00,000.00, which is ₹2,50,000.00 away.")));
    }

    @Test
    void saysWhatJustHappened() throws Exception {
        for (String[] step : new String[][] {{"submit", "Submitted."}, {"reject", "Rejected."}, {"reopen", "Back to draft."}, {"submit", "Submitted."}, {"approve", "Approved."}}) {
            web.perform(post("/agreements/1/" + step[0]).param("note", "Because")).andExpect(status().is3xxRedirection())
                    .andExpect(flash().attribute("done", startsWith(step[1])));
        }
        web.perform(post("/agreements/1/submit")).andExpect(flash().attributeExists("error"));
    }

    @Test
    void showsHistoryInIndianTime() throws Exception {
        db.sql("UPDATE agreement_history SET changed_at = '2026-12-23 19:34:00' WHERE agreement_id = 1").update();
        web.perform(get("/agreements/1")).andExpect(content().string(containsString("24 Dec 2026, 01:04")));
    }

    @Test
    void approvalFollowsItsSteps() throws Exception {
        move(ASHA, "approve", "").andExpect(status().isConflict());
        move(ASHA, "submit", "").andExpect(jsonPath("$.status").value("SUBMITTED"));
        web.perform(put("/api/agreements/1").contentType(APPLICATION_JSON).content(agreement(""))).andExpect(status().isConflict());
        move(ASHA, "reject", " ").andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").value("Say why you are rejecting it"));
        move(ASHA, "reject", "Rate is too high").andExpect(jsonPath("$.status").value("REJECTED"));
        web.perform(get("/agreements/1")).andExpect(content().string(containsString("Rate is too high")));
        move(ASHA, "reopen", "").andExpect(jsonPath("$.status").value("DRAFT"));
        web.perform(put("/api/agreements/1").contentType(APPLICATION_JSON).content(agreement("name=\"Lower rate\"")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Lower rate"))
                .andExpect(jsonPath("$.products", hasSize(1))).andExpect(jsonPath("$.levels", hasSize(1)));
        approve(ASHA);
        for (String action : List.of("submit", "approve", "reject", "reopen")) {
            move(ASHA, action, "again").andExpect(status().isConflict());
        }
    }

    @Test
    void neverPaysTwiceForTheSameSale() throws Exception {
        approve(ASHA);
        create("startDate=\"2026-12-31\";endDate=\"2027-12-31\"").andExpect(status().isCreated());
        long overlapping = db.sql("SELECT MAX(id) FROM agreements").query(Long.class).single();
        move(overlapping, "submit", "");
        move(overlapping, "approve", "").andExpect(status().isConflict()).andExpect(jsonPath("$.detail", containsString("already covers")));

        for (String fine : List.of("startDate=\"2027-01-01\";endDate=\"2027-12-31\"", "productIds=[5]", "customerId=2")) {
            create(fine).andExpect(status().isCreated());
            approve(db.sql("SELECT MAX(id) FROM agreements").query(Long.class).single());
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "name=\" \"                                                       | Give the agreement a name",
            "customerId=99                                                    | Choose a customer from the list",
            "productIds=[]                                                    | Choose at least one product",
            "productIds=[1, 99]                                               | Choose products from the list",
            "endDate=\"2025-12-31\"                                           | The end date is before the start date",
            "rule=\"../rules/top-rate\"                                       | There is no rebate rule called",
            "levels=[]                                                        | Add at least one rebate level",
            "levels=[{\"from\": 0, \"percent\": 101}]                         | Percentages must be from 0 to 100",
            "levels=[{\"from\": -1, \"percent\": 1}]                          | Level amounts must be 0 or more",
            "levels=[{\"from\": 5, \"percent\": 1}, {\"from\": 5.00, \"percent\": 2}] | Two levels start at the same amount",
    })
    void explainsWhatIsWrongWithAnAgreement(String change, String message) throws Exception {
        create(change).andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail", containsString(message)));
        web.perform(get("/api/agreements")).andExpect(jsonPath("$", hasSize(2)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "sale_ref,sold_on,product\nA,2026-01-01,CRM Pro Licence\n",
            HEADER + "A,2026-01-01,CRM Pro Licence,Asha Infotech,1,10\nB,\"2026-01-01,CRM Pro Licence,Asha Infotech,1,10\n",
            "sale_ref,sale_ref\n1,2\n",
    })
    void storesNothingFromAnUnreadableFile(String csv) throws Exception {
        importCsv(csv).andExpect(status().isBadRequest());
        web.perform(get("/api/report")).andExpect(jsonPath("$.customers", hasSize(0)));
    }

    @Test
    void readsFilesSavedByExcel() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "sales.csv", "text/csv",
                ("\uFEFF" + HEADER + "A,2026-01-01,CRM Pro Licence,Asha Infotech,1,10\r\nB,2026-01-01\r\n,,,,,\r\n").getBytes("UTF-8"));
        web.perform(multipart("/sales").file(file)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Imported 1, skipped 0 already stored, found 2 bad.")))
                .andExpect(content().string(containsString("See the report")))
                .andExpect(content().string(containsString("Has 2 columns instead of 6")));
    }

    @Test
    void createsAnAgreementFromTheForm() throws Exception {
        web.perform(post("/agreements").param("name", "<b>Mine</b>").param("customerId", "2").param("productIds", "3", "4")
                        .param("startDate", "2026-04-01").param("endDate", "2027-03-31").param("rule", "each-band")
                        .param("levelFrom", "10,00,000", "5,00,000", "").param("levelPercent", "3", "2", ""))
                .andExpect(status().is3xxRedirection());
        long id = db.sql("SELECT MAX(id) FROM agreements").query(Long.class).single();
        web.perform(get("/agreements/{id}", id).param("amount", "12,00,000")).andExpect(status().isOk())
                .andExpect(content().string(containsString("₹16,000.00"))).andExpect(content().string(containsString("₹36,000.00")))
                .andExpect(content().string(containsString("&lt;b&gt;Mine"))).andExpect(content().string(not(containsString("<b>Mine"))));
        web.perform(get("/agreements/{id}/edit", id)).andExpect(content().string(containsString("value=\"5,00,000\"")));

        web.perform(post("/agreements").param("name", "Kept text").param("levelFrom", "abc").param("levelPercent", "3"))
                .andExpect(status().isBadRequest()).andExpect(content().string(containsString("Kept text")))
                .andExpect(content().string(containsString("&quot;abc&quot; is not a number")));
    }

    @Test
    void pagesHandleOddRequests() throws Exception {
        web.perform(get("/agreements/99")).andExpect(status().isNotFound()).andExpect(content().string(containsString("no agreement with number 99")));
        web.perform(get("/api/agreements/99")).andExpect(status().isNotFound());
        web.perform(get("/agreements/1").param("amount", "-5")).andExpect(status().isOk()).andExpect(content().string(containsString("0 or more")))
                .andExpect(content().string(containsString("value=\"-5\""))).andExpect(content().string(not(containsString("Rebate type</th>"))));
        web.perform(post("/agreements/1/submit").header("Sec-Fetch-Site", "cross-site")).andExpect(status().isForbidden());
        web.perform(get("/api/agreements/1")).andExpect(jsonPath("$.status").value("DRAFT"));
        web.perform(get("/api/rules")).andExpect(jsonPath("$", hasSize(2)));
        for (String page : List.of("/agreements", "/agreements/new", "/agreements/1", "/agreements/1/edit", "/sales", "/report")) {
            web.perform(get(page)).andExpect(status().isOk()).andExpect(content().string(startsWith("<!DOCTYPE html>")));
        }
    }

    /** Needs a real server, because MockMvc has no error pages or file size limit. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "/no-such-page | 0       | 404 | There is no page at this address",
            "/sales        | 2100000 | 413 | That file is too big",
            "/sales        | 100     | 400 | The file is missing these columns",
            "/api/sales    | 100     | 415 | That request was not accepted",
    })
    void explainsErrorsInTheBrowser(String path, int size, int status, String message) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("Accept", "text/html,*/*");
        if (size > 0) {
            request.header("Content-Type", "multipart/form-data; boundary=edge").POST(BodyPublishers.ofString(
                    "--edge\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.csv\"\r\n\r\n" + "a".repeat(size) + "\r\n--edge--\r\n"));
        }
        HttpResponse<String> response = HttpClient.newHttpClient().send(request.build(), BodyHandlers.ofString());
        assertEquals(status, response.statusCode());
        assertTrue(response.body().contains(message), response.body());
    }
}
