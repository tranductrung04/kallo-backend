package com.healthcare.kallo.service.food.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

class OpenFoodFactsClientTest {

  private OpenFoodFactsClient client;
  private MockRestServiceServer mockServer;

  @BeforeEach
  void setUp() {
    client = new OpenFoodFactsClient(new ObjectMapper());
    RestClient.Builder builder = RestClient.builder().baseUrl("https://world.openfoodfacts.org");
    mockServer = MockRestServiceServer.bindTo(builder).build();
    ReflectionTestUtils.setField(client, "restClient", builder.build());
  }

  @Test
  void returnsFoundWithTruncatedStringsWhenPayloadValid() {
    String longName = "A".repeat(300);
    String json = """
        {
          "status": 1,
          "product": {
            "product_name": "%s",
            "serving_size": "%s",
            "serving_quantity": 50,
            "image_front_url": "https://images.openfoodfacts.org/sample.jpg",
            "nutriments": {
              "energy-kcal_100g": 420.5,
              "proteins_100g": 10.2,
              "carbohydrates_100g": 65.0,
              "fat_100g": 12.0
            }
          }
        }
        """.formatted(longName, "S".repeat(120));
    mockServer
        .expect(requestTo("https://world.openfoodfacts.org/api/v2/product/123456.json"))
        .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

    OpenFoodFactsClient.FetchResult result = client.fetchProduct("123456");

    assertThat(result).isInstanceOf(OpenFoodFactsClient.FetchResult.Found.class);
    var dto = ((OpenFoodFactsClient.FetchResult.Found) result).product();
    assertThat(dto.name()).hasSize(255);
    assertThat(dto.defaultServingName()).hasSize(100);
    assertThat(dto.caloriesPer100g()).isEqualByComparingTo("420.5");
    assertThat(dto.defaultServingGrams()).isEqualByComparingTo("50.0");
    assertThat(dto.imageUrl()).isEqualTo("https://images.openfoodfacts.org/sample.jpg");
  }

  @Test
  void treatsMissingKcalOrOverflowingNutrientsAsNotFound() {
    String missingKcal = """
        {
          "status": 1,
          "product": {
            "product_name": "Zero data snack",
            "nutriments": {}
          }
        }
        """;
    mockServer
        .expect(requestTo("https://world.openfoodfacts.org/api/v2/product/111111.json"))
        .andRespond(withSuccess(missingKcal, MediaType.APPLICATION_JSON));
    assertThat(client.fetchProduct("111111"))
        .isInstanceOf(OpenFoodFactsClient.FetchResult.NotFound.class);
    mockServer.reset();

    String overflow = """
        {
          "status": 1,
          "product": {
            "product_name": "Bad numbers",
            "nutriments": {
              "energy-kcal_100g": 200,
              "proteins_100g": 50000
            }
          }
        }
        """;
    mockServer
        .expect(requestTo("https://world.openfoodfacts.org/api/v2/product/222222.json"))
        .andRespond(withSuccess(overflow, MediaType.APPLICATION_JSON));
    assertThat(client.fetchProduct("222222"))
        .isInstanceOf(OpenFoodFactsClient.FetchResult.NotFound.class);
  }

  @Test
  void distinguishes404NotFoundFrom429And5xxAndTimeoutUnavailable() {
    mockServer
        .expect(requestTo("https://world.openfoodfacts.org/api/v2/product/404000.json"))
        .andRespond(withStatus(HttpStatus.NOT_FOUND));
    assertThat(client.fetchProduct("404000"))
        .isInstanceOf(OpenFoodFactsClient.FetchResult.NotFound.class);
    mockServer.reset();

    mockServer
        .expect(requestTo("https://world.openfoodfacts.org/api/v2/product/429000.json"))
        .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
    assertThat(client.fetchProduct("429000"))
        .isInstanceOf(OpenFoodFactsClient.FetchResult.Unavailable.class);
    mockServer.reset();

    mockServer
        .expect(requestTo("https://world.openfoodfacts.org/api/v2/product/503000.json"))
        .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
    assertThat(client.fetchProduct("503000"))
        .isInstanceOf(OpenFoodFactsClient.FetchResult.Unavailable.class);
    mockServer.reset();

    mockServer
        .expect(requestTo("https://world.openfoodfacts.org/api/v2/product/999000.json"))
        .andRespond(request -> {
          throw new ResourceAccessException("Read timed out", new SocketTimeoutException());
        });
    assertThat(client.fetchProduct("999000"))
        .isInstanceOf(OpenFoodFactsClient.FetchResult.Unavailable.class);
  }
}
