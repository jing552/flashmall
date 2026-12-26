package com.flashmall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.flashmall.support.ApiTestSupport;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = "flashmall.order.payment-timeout=8s")
@AutoConfigureMockMvc
@Testcontainers
class MultiSkuIntegrationTest extends ApiTestSupport {

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("flashmall")
            .withUsername("flashmall")
            .withPassword("flashmall");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @Container
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-management-alpine");

    @DynamicPropertySource
    static void middlewareProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", () -> RABBIT.getAmqpPort());
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
    }

    @Test
    void multiSkuCatalogCartOrderAndInventoryLifecycleWorks() throws Exception {
        String adminToken = adminToken();
        long categoryId = createCategory(adminToken, "多规格分类");
        String productName = "多规格机械键盘-" + UUID.randomUUID().toString().substring(0, 8);

        expectError(post("/api/admin/products"), adminToken, 400, 40000, "规格组合不能重复，请检查规格值",
                productBody(categoryId, productName + "-重复", List.of(
                        sku("86键", "黑色", "199.00", 5),
                        sku("86键", "黑色", "209.00", 4))));
        expectError(post("/api/admin/products"), adminToken, 400, 40000, "同一规格内属性名称不能重复，请调整",
                productBody(categoryId, productName + "-重名属性", List.of(
                        Map.of("specs", List.of(
                                        Map.of("name", "颜色", "value", "黑色"),
                                        Map.of("name", "颜色", "value", "白色")),
                                "price", new BigDecimal("199.00"), "stock", 2))));

        JsonNode created = okData(post("/api/admin/products"), adminToken,
                productBody(categoryId, productName, fourSkus("199.00", "209.00", "179.00", "189.00")));
        long productId = created.get("id").asLong();
        assertThat(created.get("status").asText()).isEqualTo("OFF_SHELF");
        assertThat(created.get("price").decimalValue()).isEqualByComparingTo("179.00");
        assertThat(created.get("stock").asInt()).isEqualTo(14);
        assertThat(created.get("skus")).hasSize(4);
        expectError(get("/api/products/" + productId), null, 404, 40400, "商品不存在或已下架");

        okData(patch("/api/admin/products/" + productId + "/status"), adminToken, Map.of("status", "ON_SALE"));
        JsonNode publicDetail = okData(get("/api/products/" + productId), null, null);
        assertThat(publicDetail.get("price").decimalValue()).isEqualByComparingTo("179.00");
        assertThat(publicDetail.get("stock").asInt()).isEqualTo(14);
        assertThat(publicDetail.get("skus")).hasSize(4);
        long sku86Black = skuId(publicDetail, "86键", "黑色");
        long sku86White = skuId(publicDetail, "86键", "白色");
        long sku68Black = skuId(publicDetail, "68键", "黑色");
        long sku68White = skuId(publicDetail, "68键", "白色");
        assertThat(skuOf(publicDetail, sku86Black).get("price").decimalValue()).isEqualByComparingTo("199.00");
        assertThat(skuOf(publicDetail, sku86Black).get("specSummary").asText()).isEqualTo("键位：86键 / 颜色：黑色");

        JsonNode publicPage = okData(get("/api/products?keyword=" + productName), null, null);
        assertThat(publicPage.get("total").asLong()).isEqualTo(1);
        assertThat(publicPage.get("records").get(0).get("price").decimalValue()).isEqualByComparingTo("179.00");
        assertThat(publicPage.get("records").get(0).get("stock").asInt()).isEqualTo(14);

        String userToken = loginToken(registerUser(), "pass1234");
        expectError(post("/api/cart/items"), userToken, 409, 40900, "所选商品规格不存在或已下架，请刷新后重试",
                Map.of("productId", productId, "skuId", 99999999L, "quantity", 1));

        JsonNode cart = okData(post("/api/cart/items"), userToken,
                Map.of("productId", productId, "skuId", sku86Black, "quantity", 2));
        assertThat(cart.get("items")).hasSize(1);
        assertThat(cart.get("items").get(0).get("skuId").asLong()).isEqualTo(sku86Black);
        assertThat(cart.get("items").get(0).get("skuName").asText()).isEqualTo("键位：86键 / 颜色：黑色");
        assertThat(cart.get("items").get(0).get("price").decimalValue()).isEqualByComparingTo("199.00");
        assertThat(cart.get("totalAmount").decimalValue()).isEqualByComparingTo("398.00");

        cart = okData(post("/api/cart/items"), userToken,
                Map.of("productId", productId, "skuId", sku68White, "quantity", 1));
        assertThat(cart.get("items")).hasSize(2);
        assertThat(cart.get("totalQuantity").asInt()).isEqualTo(3);
        assertThat(cart.get("totalAmount").decimalValue()).isEqualByComparingTo("587.00");

        cart = okData(post("/api/cart/items"), userToken,
                Map.of("productId", productId, "skuId", sku86Black, "quantity", 1));
        assertThat(cart.get("items")).hasSize(2);
        JsonNode blackLine = cartLine(cart, sku86Black);
        assertThat(blackLine.get("quantity").asInt()).isEqualTo(3);
        assertThat(blackLine.get("subtotal").decimalValue()).isEqualByComparingTo("597.00");

        cart = okData(put("/api/cart/items/" + sku68White), userToken, Map.of("quantity", 2));
        assertThat(cartLine(cart, sku68White).get("quantity").asInt()).isEqualTo(2);
        assertThat(cart.get("totalAmount").decimalValue()).isEqualByComparingTo("975.00");
        expectError(put("/api/cart/items/" + sku68White), userToken, 409, 40900,
                "「" + productName + "（键位：68键 / 颜色：白色）」库存不足，请减少购买数量后再试",
                Map.of("quantity", 3));
        expectError(post("/api/cart/items"), userToken, 409, 40900,
                "「" + productName + "（键位：68键 / 颜色：白色）」库存不足，请调整购物车中的数量后再试",
                Map.of("productId", productId, "skuId", sku68White, "quantity", 1));

        okData(delete("/api/cart/items/" + sku68White), userToken, null);
        assertThat(okData(get("/api/cart"), userToken, null).get("items")).hasSize(1);
        cart = okData(post("/api/cart/items"), userToken,
                Map.of("productId", productId, "skuId", sku68White, "quantity", 1));
        assertThat(cart.get("items")).hasSize(2);

        expectError(post("/api/orders"), userToken, 400, 40000, "同一商品规格请合并购买数量后再下单",
                orderBody(List.of(cartItem(productId, sku86Black, 1), cartItem(productId, sku86Black, 2)), null));
        expectError(post("/api/orders"), userToken, 409, 40900,
                "「" + productName + "（键位：86键 / 颜色：黑色）」库存不足，请调整购买数量后再试",
                orderBody(List.of(cartItem(productId, sku86Black, 6)), null));

        JsonNode order = createOrderAndAwait(userToken,
                orderBody(List.of(cartItem(productId, sku86Black, 2), cartItem(productId, sku68White, 1)), null));
        assertThat(order.get("totalAmount").decimalValue()).isEqualByComparingTo("587.00");
        assertThat(order.get("items")).hasSize(2);
        JsonNode orderItem86 = orderItem(order, sku86Black);
        JsonNode orderItem68 = orderItem(order, sku68White);
        assertThat(orderItem86.get("skuName").asText()).isEqualTo("键位：86键 / 颜色：黑色");
        assertThat(orderItem86.get("unitPrice").decimalValue()).isEqualByComparingTo("199.00");
        assertThat(orderItem68.get("skuName").asText()).isEqualTo("键位：68键 / 颜色：白色");
        assertThat(orderItem68.get("unitPrice").decimalValue()).isEqualByComparingTo("189.00");
        assertThat(order.get("seckillActivityId")).isNull();

        JsonNode afterOrder = okData(get("/api/products/" + productId), null, null);
        assertThat(afterOrder.get("stock").asInt()).isEqualTo(11);
        assertThat(skuOf(afterOrder, sku86Black).get("stock").asInt()).isEqualTo(3);
        assertThat(skuOf(afterOrder, sku68White).get("stock").asInt()).isEqualTo(1);
        assertThat(okData(get("/api/cart"), userToken, null).get("items")).isEmpty();
        assertThat(okData(get("/api/admin/products/" + productId + "/inventory"), adminToken, null)
                .get("stock").asInt()).isEqualTo(11);

        JsonNode cancelled = okData(post("/api/orders/" + order.get("id").asLong() + "/cancel"), userToken, null);
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        JsonNode afterCancel = okData(get("/api/products/" + productId), null, null);
        assertThat(afterCancel.get("stock").asInt()).isEqualTo(14);
        assertThat(skuOf(afterCancel, sku86Black).get("stock").asInt()).isEqualTo(5);
        assertThat(skuOf(afterCancel, sku68White).get("stock").asInt()).isEqualTo(2);

        JsonNode legacyOrder = createOrderAndAwait(userToken,
                orderBody(List.of(Map.of("productId", productId, "quantity", 1)), null));
        assertThat(legacyOrder.get("items").get(0).get("skuId").asLong()).isEqualTo(sku86Black);
        assertThat(legacyOrder.get("items").get(0).get("unitPrice").decimalValue()).isEqualByComparingTo("199.00");
        assertThat(legacyOrder.get("totalAmount").decimalValue()).isEqualByComparingTo("199.00");
        okData(post("/api/orders/" + legacyOrder.get("id").asLong() + "/cancel"), userToken, null);

        JsonNode updated = okData(put("/api/admin/products/" + productId), adminToken,
                updateBody(categoryId, productName, List.of(
                        sku("86键", "黑色", "209.00", 6),
                        sku("68键", "黑色", "169.00", 3),
                        sku("68键", "白色", "189.00", 2))));
        assertThat(updated.get("price").decimalValue()).isEqualByComparingTo("169.00");
        assertThat(updated.get("stock").asInt()).isEqualTo(11);
        assertThat(updated.get("skus")).hasSize(3);
        JsonNode afterSkuUpdate = okData(get("/api/products/" + productId), null, null);
        assertThat(afterSkuUpdate.get("skus")).hasSize(3);
        assertThat(skuOf(afterSkuUpdate, sku86White)).isNull();
        assertThat(skuOf(afterSkuUpdate, sku86Black).get("price").decimalValue()).isEqualByComparingTo("209.00");

        JsonNode skuStockUpdated = okData(
                put("/api/admin/products/" + productId + "/skus/" + sku86Black + "/inventory"),
                adminToken, Map.of("stock", 9));
        assertThat(skuStockUpdated.get("stock").asInt()).isEqualTo(9);
        assertThat(skuStockUpdated.get("totalStock").asInt()).isEqualTo(14);
        JsonNode afterSkuStock = okData(get("/api/products/" + productId), null, null);
        assertThat(afterSkuStock.get("stock").asInt()).isEqualTo(14);
        assertThat(skuOf(afterSkuStock, sku86Black).get("stock").asInt()).isEqualTo(9);
        expectError(put("/api/admin/products/" + productId + "/skus/" + sku86White + "/inventory"),
                adminToken, 404, 40400, "商品规格不存在或已下架，请刷新后重试", Map.of("stock", 3));

        JsonNode legacyInventory = okData(put("/api/admin/products/" + productId + "/inventory"),
                adminToken, Map.of("stock", 20));
        assertThat(legacyInventory.get("stock").asInt()).isEqualTo(20);
        JsonNode afterLegacyInventory = okData(get("/api/products/" + productId), null, null);
        assertThat(afterLegacyInventory.get("stock").asInt()).isEqualTo(20);
        assertThat(skuOf(afterLegacyInventory, sku86Black).get("stock").asInt()).isEqualTo(15);
    }

    @Test
    void seckillBindsToSpecificSkuAndReleasesThatSkuStock() throws Exception {
        String adminToken = adminToken();
        long categoryId = createCategory(adminToken, "规格秒杀分类");
        String productName = "规格秒杀键盘-" + UUID.randomUUID().toString().substring(0, 8);
        JsonNode created = okData(post("/api/admin/products"), adminToken,
                productBody(categoryId, productName, List.of(
                        sku("86键", "黑色", "199.00", 5),
                        sku("68键", "白色", "189.00", 3))));
        long productId = created.get("id").asLong();
        okData(patch("/api/admin/products/" + productId + "/status"), adminToken, Map.of("status", "ON_SALE"));
        JsonNode product = okData(get("/api/products/" + productId), null, null);
        long sku86Black = skuId(product, "86键", "黑色");
        long sku68White = skuId(product, "68键", "白色");

        expectError(post("/api/admin/seckill/activities"), adminToken, 400, 40000,
                "秒杀价需低于商品原价，请调整",
                seckillBody("高价规格秒杀", productId, sku68White, "190.00", 1, 1));

        JsonNode defaultActivity = okData(post("/api/admin/seckill/activities"), adminToken,
                seckillBody("默认规格秒杀", productId, null, "99.00", 2, 1));
        long defaultActivityId = defaultActivity.get("id").asLong();
        assertThat(defaultActivity.get("skuId").asLong()).isEqualTo(sku86Black);
        assertThat(defaultActivity.get("skuName").asText()).isEqualTo("键位：86键 / 颜色：黑色");
        assertThat(defaultActivity.get("productPrice").decimalValue()).isEqualByComparingTo("199.00");

        JsonNode secondActivity = okData(post("/api/admin/seckill/activities"), adminToken,
                seckillBody("白色款秒杀", productId, sku68White, "89.00", 1, 1));
        long secondActivityId = secondActivity.get("id").asLong();
        assertThat(secondActivity.get("skuId").asLong()).isEqualTo(sku68White);
        assertThat(secondActivity.get("productPrice").decimalValue()).isEqualByComparingTo("189.00");

        JsonNode publicView = findById(okData(get("/api/seckill/activities"), null, null), secondActivityId);
        assertThat(publicView).isNotNull();
        assertThat(publicView.get("skuId").asLong()).isEqualTo(sku68White);
        assertThat(publicView.get("skuName").asText()).isEqualTo("键位：68键 / 颜色：白色");
        assertThat(publicView.get("productPrice").decimalValue()).isEqualByComparingTo("189.00");
        assertThat(publicView.get("seckillPrice").decimalValue()).isEqualByComparingTo("89.00");
        assertThat(publicView.has("totalQuantity")).isFalse();
        assertThat(publicView.has("claimedCount")).isFalse();
        assertThat(publicView.has("stock")).isFalse();

        String userToken = loginToken(registerUser(), "pass1234");
        expectError(post("/api/orders"), userToken, 400, 40000, "秒杀商品信息有变化，请刷新后重试",
                orderBodyWithSeckill(List.of(cartItem(productId, sku68White, 1)), defaultActivityId));
        expectError(post("/api/orders"), userToken, 400, 40000, "秒杀商品信息有变化，请刷新后重试",
                orderBodyWithSeckill(List.of(cartItem(productId, sku86Black, 1)), secondActivityId));

        JsonNode order = createOrderAndAwait(userToken,
                orderBodyWithSeckill(List.of(cartItem(productId, sku68White, 1)), secondActivityId));
        assertThat(order.get("seckillActivityId").asLong()).isEqualTo(secondActivityId);
        assertThat(order.get("originalAmount").decimalValue()).isEqualByComparingTo("89.00");
        assertThat(order.get("totalAmount").decimalValue()).isEqualByComparingTo("89.00");
        JsonNode item = order.get("items").get(0);
        assertThat(item.get("skuId").asLong()).isEqualTo(sku68White);
        assertThat(item.get("skuName").asText()).isEqualTo("键位：68键 / 颜色：白色");
        assertThat(item.get("unitPrice").decimalValue()).isEqualByComparingTo("89.00");

        JsonNode afterOrder = okData(get("/api/products/" + productId), null, null);
        assertThat(afterOrder.get("stock").asInt()).isEqualTo(7);
        assertThat(skuOf(afterOrder, sku86Black).get("stock").asInt()).isEqualTo(5);
        assertThat(skuOf(afterOrder, sku68White).get("stock").asInt()).isEqualTo(2);

        JsonNode cancelled = okData(post("/api/orders/" + order.get("id").asLong() + "/cancel"), userToken, null);
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        JsonNode afterCancel = okData(get("/api/products/" + productId), null, null);
        assertThat(afterCancel.get("stock").asInt()).isEqualTo(8);
        assertThat(skuOf(afterCancel, sku68White).get("stock").asInt()).isEqualTo(3);
        JsonNode adminActivities = okData(get("/api/admin/seckill/activities?keyword=白色款秒杀"), adminToken, null);
        JsonNode updatedActivity = findById(adminActivities.get("records"), secondActivityId);
        assertThat(updatedActivity).isNotNull();
        assertThat(updatedActivity.get("claimedCount").asInt()).isZero();
        assertThat(updatedActivity.get("skuId").asLong()).isEqualTo(sku68White);
    }

    private long createCategory(String adminToken, String name) throws Exception {
        String uniqueName = name + "-" + UUID.randomUUID().toString().substring(0, 8);
        return okData(post("/api/admin/categories"), adminToken,
                Map.of("name", uniqueName, "sortOrder", 1)).get("id").asLong();
    }

    private List<Map<String, Object>> fourSkus(String p86Black, String p86White, String p68Black, String p68White) {
        return List.of(
                sku("86键", "黑色", p86Black, 5),
                sku("86键", "白色", p86White, 4),
                sku("68键", "黑色", p68Black, 3),
                sku("68键", "白色", p68White, 2));
    }

    private Map<String, Object> sku(String size, String color, String price, int stock) {
        Map<String, Object> sku = new LinkedHashMap<>();
        sku.put("specs", List.of(
                Map.of("name", "键位", "value", size),
                Map.of("name", "颜色", "value", color)));
        sku.put("price", new BigDecimal(price));
        sku.put("stock", stock);
        sku.put("imageUrl", "");
        return sku;
    }

    private Map<String, Object> productBody(long categoryId, String name, List<Map<String, Object>> skus) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryId", categoryId);
        body.put("name", name);
        body.put("description", "多规格测试商品");
        body.put("imageUrl", "/demo-products/keyboard.jpg");
        body.put("price", new BigDecimal("179.00"));
        body.put("stock", 100);
        body.put("skus", skus);
        return body;
    }

    private Map<String, Object> updateBody(long categoryId, String name, List<Map<String, Object>> skus) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryId", categoryId);
        body.put("name", name);
        body.put("description", "多规格测试商品（已更新）");
        body.put("imageUrl", "/demo-products/keyboard.jpg");
        body.put("price", new BigDecimal("179.00"));
        body.put("skus", skus);
        return body;
    }

    private long skuId(JsonNode product, String size, String color) {
        for (JsonNode sku : product.get("skus")) {
            JsonNode specs = sku.get("specs");
            if (specs.size() == 2
                    && "键位".equals(specs.get(0).get("name").asText())
                    && size.equals(specs.get(0).get("value").asText())
                    && "颜色".equals(specs.get(1).get("name").asText())
                    && color.equals(specs.get(1).get("value").asText())) {
                return sku.get("id").asLong();
            }
        }
        throw new AssertionError("SKU not found: " + size + "/" + color);
    }

    private JsonNode skuOf(JsonNode product, long skuId) {
        for (JsonNode sku : product.get("skus")) {
            if (sku.get("id").asLong() == skuId) {
                return sku;
            }
        }
        return null;
    }

    private JsonNode cartLine(JsonNode cart, long skuId) {
        for (JsonNode item : cart.get("items")) {
            if (item.get("skuId").asLong() == skuId) {
                return item;
            }
        }
        throw new AssertionError("Cart line not found: " + skuId);
    }

    private JsonNode orderItem(JsonNode order, long skuId) {
        for (JsonNode item : order.get("items")) {
            if (item.get("skuId").asLong() == skuId) {
                return item;
            }
        }
        throw new AssertionError("Order item not found: " + skuId);
    }

    private JsonNode findById(JsonNode array, long id) {
        for (JsonNode item : array) {
            if (item.get("id").asLong() == id) {
                return item;
            }
        }
        return null;
    }

    private Map<String, Object> cartItem(long productId, long skuId, int quantity) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("productId", productId);
        item.put("skuId", skuId);
        item.put("quantity", quantity);
        return item;
    }

    private Map<String, Object> orderBody(List<Map<String, Object>> items, Long seckillId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", items);
        body.put("receiverName", "张三");
        body.put("receiverPhone", "13800138000");
        body.put("receiverAddress", "上海市浦东新区测试路 1 号");
        if (seckillId != null) {
            body.put("seckillId", seckillId);
        }
        return body;
    }

    private Map<String, Object> orderBodyWithSeckill(List<Map<String, Object>> items, long seckillId) {
        return orderBody(new ArrayList<>(items), seckillId);
    }

    private Map<String, Object> seckillBody(String name, long productId, Long skuId, String seckillPrice,
                                            int totalQuantity, int perUserLimit) {
        DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name + "-" + UUID.randomUUID().toString().substring(0, 6));
        body.put("productId", productId);
        if (skuId != null) {
            body.put("skuId", skuId);
        }
        body.put("seckillPrice", new BigDecimal(seckillPrice));
        body.put("totalQuantity", totalQuantity);
        body.put("perUserLimit", perUserLimit);
        body.put("startTime", now.minusHours(1).format(formatter));
        body.put("endTime", now.plusDays(1).format(formatter));
        body.put("description", "规格秒杀测试");
        return body;
    }
}
