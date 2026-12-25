package com.nithingodugu.tomatolive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nithingodugu.tomatolive.config.JwtConfig;
import com.nithingodugu.tomatolive.dto.Actor;
import com.nithingodugu.tomatolive.service.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderFlowTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate db;
    @Autowired DispatchService dispatch;
    @Autowired OrderService orders;
    @Autowired RouteService routes;
    @Autowired JwtConfig jwt;

    static final String secret = UUID.randomUUID().toString();
    static final AtomicInteger latitude = new AtomicInteger(10);
    JsonNode restaurant, customer, other, rider, second;
    int lat;
    String body;

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        registry.add("tomato.webhook", () -> secret);
    }

    @BeforeEach
    void setup() throws Exception {
        lat = latitude.incrementAndGet();
        var actors = json(mvc.perform(post("/api/eval/actors").contentType("application/json").content("""
                {"riders":2,"restaurants":1,"customers":2,"rider_capacity":2,"near":{"lat":%d,"lng":78}}
                """.formatted(lat))).andExpect(status().isOk()));
        restaurant = actors.at("/restaurants/0");
        customer = actors.at("/customers/0");
        other = actors.at("/customers/1");
        rider = actors.at("/riders/0");
        second = actors.at("/riders/1");
        body = "{\"restaurant_id\":\"" + id(restaurant) + "\",\"total\":250}";
    }

    JsonNode json(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    String id(JsonNode actor) {
        return actor.get("id").asText();
    }

    MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request, JsonNode actor) {
        return request.header("Authorization", "Bearer " + actor.get("token").asText()).contentType("application/json");
    }

    String create(String key) throws Exception {
        return id(json(mvc.perform(auth(post("/api/orders"), customer).header("Idempotency-Key", key)
                .content(body)).andExpect(status().isOk())));
    }

    ResultActions change(String id, JsonNode actor, String status) throws Exception {
        return mvc.perform(auth(post("/api/orders/{id}/status", id), actor)
                .content("{\"status\":\"" + status + "\"}"));
    }

    ResultActions pay(String id, int amount, long age, String suffix) throws Exception {
        long now = Instant.now().getEpochSecond() - age;
        String event = """
                { "type": "payment.succeeded", "id":"evt-%s","data":{"order_id":"%s","amount":%d}}
                """.formatted(id, id, amount);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(UTF_8), "HmacSHA256"));
        String sig = HexFormat.of().formatHex(mac.doFinal((now + "." + event).getBytes(UTF_8)));
        return mvc.perform(post("/api/payments/webhook").contentType("application/json")
                .header("X-Signature", "t=" + now + ",v1=" + sig).content(event + suffix));
    }

    String ready() throws Exception {
        String id = create(UUID.randomUUID().toString());
        pay(id, 250, 0, "").andExpect(status().isOk());
        change(id, restaurant, "ACCEPTED").andExpect(status().isOk());
        change(id, restaurant, "READY").andExpect(status().isOk());
        return id;
    }

    void ping(JsonNode who, double offset) throws Exception {
        mvc.perform(auth(post("/api/riders/{id}/location", id(who)), who)
                .content("{\"lat\":" + (lat + offset) + ",\"lng\":78}")).andExpect(status().isOk());
    }

    interface Task<T> { T run(int i) throws Exception; }

    <T> List<T> race(int count, Task<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        var start = new CyclicBarrier(count);
        try {
            List<Future<T>> results = new ArrayList<>();
            for (int n = 0; n < count; n++) {
                int i = n;
                results.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return task.run(i);
                }));
            }
            List<T> values = new ArrayList<>();
            for (Future<T> result : results) values.add(result.get(15, TimeUnit.SECONDS));
            return values;
        } finally {
            pool.shutdownNow();
        }
    }

    int accept(JsonNode who, String offer) throws Exception {
        return mvc.perform(auth(post("/api/riders/{id}/offers/{offer}/accept", id(who), offer), who))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void sameKeyParallelRequests() throws Exception {
        var ids = race(12, i -> create("repeat"));
        assertEquals(1, new HashSet<>(ids).size());
        mvc.perform(auth(post("/api/orders"), customer).header("Idempotency-Key","repeat")
                .content(body.replace(":250",":300"))).andExpect(status().isConflict());
        mvc.perform(auth(get("/api/orders/" + ids.get(0)), other)).andExpect(status().isForbidden());
        mvc.perform(get("/api/orders/" + ids.get(0))).andExpect(status().isUnauthorized());
    }

    @Test
    void paymentAndStatusRules() throws Exception {
        String id = create("new");
        change(id, restaurant, "ACCEPTED").andExpect(status().isConflict());
        pay(id, 250, 0, " ").andExpect(status().isUnauthorized());
        pay(id, 250, 301, "").andExpect(status().isUnauthorized());
        pay(id, 100, 0, "").andExpect(status().isConflict());
        pay(id, 250, 0, "").andExpect(status().isOk());
        pay(id, 250, 0, "").andExpect(status().isConflict());
        change(id, customer, "ACCEPTED").andExpect(status().isForbidden());
        change(id, restaurant, "READY").andExpect(status().isConflict());
        change(id, customer, "CANCELLED").andExpect(status().isOk());
        change(id, restaurant, "ACCEPTED").andExpect(status().isConflict());
    }

    @Test
    void onlyOneAcceptWins() throws Exception {
        String id = ready();
        ping(rider, 0);
        race(8, i -> { dispatch.dispatch(id, false); return true; });
        var offers = dispatch.offers(id(rider));
        assertEquals(1, offers.size());
        List<Integer> codes = race(16, i -> accept(rider, offers.get(0).offerId()));
        assertEquals(1, Collections.frequency(codes, 200));
        assertEquals(15, Collections.frequency(codes, 409));
        assertEquals(id(rider), orders.find(id, false).riderId());
    }

    @Test
    void capacityHeldAcrossOrdersAndReleasedAfterDelivery() throws Exception {
        ping(rider, 0);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 8; i++) ids.add(ready());
        race(ids.size(), i -> { dispatch.dispatch(ids.get(i), false); return true; });
        var offers = dispatch.offers(id(rider));
        assertEquals(2, offers.size());
        assertEquals(List.of(200, 200), race(2, i -> accept(rider, offers.get(i).offerId())));
        assertEquals(4, routes.route(id(rider)).size());
        String id = offers.get(0).orderId();
        change(id, rider, "DELIVERED").andExpect(status().isConflict());
        change(id, rider, "PICKED_UP").andExpect(status().isOk());
        change(id, restaurant, "CANCELLED").andExpect(status().isConflict());
        change(id, rider, "DELIVERED").andExpect(status().isOk());
        db.update("update dispatch_queue set due_at=0");
        ids.forEach(order -> dispatch.dispatch(order, false));
        assertEquals(1, dispatch.offers(id(rider)).size());
    }

    @Test
    void expiredOfferGoesToNextRider() throws Exception {
        ping(second, .01);
        ping(rider, .001);
        String id = ready();
        dispatch.dispatch(id, false);
        String old = dispatch.offers(id(rider)).get(0).offerId();
        db.update("update offers set expires_at=0 where order_id=?", id);
        assertEquals(409, accept(rider, old));
        db.update("update dispatch_queue set due_at=0 where order_id=?", id);
        dispatch.dispatch(id, false);
        assertEquals(409, accept(rider, old));
        assertEquals(200, accept(second, dispatch.offers(id(second)).get(0).offerId()));
    }

    @Test
    void supportUsesOrderAndChecksOwner() throws Exception {
        String id = ready();
        String question = "{\"order_id\":\"" + id + "\",\"question\":\"Why is it late?\"}";
        mvc.perform(auth(post("/api/support/ask"), other).content(question)).andExpect(status().isForbidden());
        mvc.perform(auth(post("/api/support/ask"), customer).content(question))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.delay_reason").value("WAITING_FOR_RIDER"));
        mvc.perform(get("/api/support/delays/" + id).header("Authorization", "Bearer " + jwt.token("ops","admin")))
                .andExpect(status().isOk());
        assertThrows(RuntimeException.class, () -> orders.getOrder(new Actor(id(other), "customer"), id));
    }

    @Test
    void streamTracksPickupAndDelivery() throws Exception {
        ping(rider, 0);
        String id = ready();
        dispatch.dispatch(id, false);
        String path = "/api/orders/" + id + "/track";
        mvc.perform(auth(get(path), other)).andExpect(status().isForbidden());
        var stream = mvc.perform(auth(get(path), customer)).andExpect(request().asyncStarted()).andReturn();
        assertEquals(200, accept(rider, dispatch.offers(id(rider)).get(0).offerId()));
        ping(rider, .01);
        change(id, rider, "PICKED_UP").andExpect(status().isOk());
        change(id, rider, "DELIVERED").andExpect(status().isOk());
        String data = stream.getResponse().getContentAsString();
        assertTrue(data.contains("event:location"));
        assertTrue(data.contains("PICKED_UP"));
        assertTrue(data.contains("DELIVERED"));
        assertTrue(data.contains("\"eta_seconds\":0"));
    }

    @Test
    void surgeCanReachFurtherAndCancellationRemovesOffer() throws Exception {
        String id = ready();
        ping(rider, .06);
        dispatch.dispatch(id, false);
        assertTrue(dispatch.offers(id(rider)).isEmpty());

        db.update("update dispatch_queue set due_at=0 where order_id=?", id);
        dispatch.dispatch(id, true);
        var offer = dispatch.offers(id(rider)).get(0);
        change(id, restaurant, "CANCELLED").andExpect(status().isOk());
        assertEquals(409, accept(rider, offer.offerId()));
        assertTrue(dispatch.offers(id(rider)).isEmpty());
    }

    @Test
    void extraOffersCannotBypassCapacityAtAcceptance() throws Exception {
        ping(rider, 0);
        List<String> offers = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            String id = ready();
            String offer = UUID.randomUUID().toString();
            offers.add(offer);
            db.update("insert into offers(order_id,offer_id,rider_id,expires_at) values (?,?,?,?)",
                    id, offer, id(rider), System.currentTimeMillis() + 30000);
        }
        var codes = race(5, i -> accept(rider, offers.get(i)));
        assertEquals(2, Collections.frequency(codes, 200));
        assertEquals(3, Collections.frequency(codes, 409));
    }

    @Test
    void validatesLocationsAndRiderOwnership() throws Exception {
        var path = "/api/riders/" + id(rider) + "/location";
        mvc.perform(auth(post(path), rider).content("{\"lat\":91,\"lng\":2}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("BAD_REQUEST"));
        mvc.perform(auth(post(path), second).content("{\"lat\":1,\"lng\":2}"))
                .andExpect(status().isForbidden());
    }
}
