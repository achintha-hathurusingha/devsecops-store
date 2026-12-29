package com.devops.store;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Requests and made-up data shared by the marketplace tests. */
abstract class MarketplaceTestSupport extends MySqlIntegrationTest {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    protected ResultActions uploadPhoto(long listingId, String token, byte[] content) throws Exception {
        return mockMvc.perform(multipart("/api/v1/seller/listings/" + listingId + "/photos")
                .file(new MockMultipartFile("file", "photo.png", "image/png", content))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    protected byte[] photo() throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_ARGB), "png", png);
        return png.toByteArray();
    }

    protected String approvedSeller(String prefix) throws Exception {
        String token = register(uniqueEmail(prefix));
        long id = json(call(post("/api/v1/seller/profile"), token, application("Shop " + prefix))
                .andExpect(status().isCreated())).get("id").asLong();
        call(post("/api/v1/admin/sellers/" + id + "/approve"), loginAdmin(), null).andExpect(status().isOk());
        return token;
    }

    /** Fourteen random digits plus the check digit that makes them a valid IMEI. */
    protected String uniqueImei() {
        String digits = "35" + String.format("%012d", ThreadLocalRandom.current().nextLong(1_000_000_000_000L));
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = (digits.charAt(i) - '0') * (i % 2 == 1 ? 2 : 1);
            sum += digit / 10 + digit % 10;
        }
        return digits + (10 - sum % 10) % 10;
    }

    protected String phone(String title, String imei, String price) {
        return "{\"deviceType\":\"PHONE\",\"title\":\"" + title + "\",\"brand\":\"Samsung\",\"model\":\"S23\","
                + "\"description\":\"Made-up listing for tests\",\"condition\":\"GOOD\",\"storageGb\":256,"
                + "\"batteryHealth\":91,\"imei\":\"" + imei + "\",\"priceLkr\":" + price + "}";
    }

    protected String application(String displayName) {
        return "{\"displayName\":\"" + displayName + "\",\"district\":\"GALLE\","
                + "\"phone\":\"0700000000\",\"bio\":\"Made-up seller for tests\"}";
    }

    protected ResultActions call(MockHttpServletRequestBuilder request, String token, String body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(request);
    }

    protected int statusOf(MockHttpServletRequestBuilder request, String token, String body) throws Exception {
        return call(request, token, body).andReturn().getResponse().getStatus();
    }

    protected JsonNode json(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    protected String register(String email) throws Exception {
        return json(mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Test Person\",\"email\":\"" + email
                                + "\",\"password\":\"StrongPass123!\"}"))
                .andExpect(status().isCreated())).get("token").asString();
    }

    protected String loginAdmin() throws Exception {
        return login("admin@devopsstore.local", "AdminTestPass123!");
    }

    protected String login(String email, String password) throws Exception {
        return json(mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())).get("token").asString();
    }

    protected String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@devopsstore.local";
    }

    protected List<Integer> runSimultaneously(List<Callable<Integer>> calls) throws Exception {
        CyclicBarrier start = new CyclicBarrier(calls.size());
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> call : calls) {
                futures.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return call.call();
                }));
            }
            List<Integer> results = new ArrayList<>();
            for (Future<Integer> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
