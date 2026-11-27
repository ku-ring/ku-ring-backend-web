package com.kustacks.kuring.ai.adapter.out.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kustacks.kuring.config.ChromaConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chroma.vectorstore.ChromaVectorStore;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.testcontainers.chromadb.ChromaDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.net.http.HttpClient;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Testcontainers
class ChromaCompatibilityTest {

    private static final String TOKEN = "isolated-integration-test-token";
    private static final String COLLECTION = "existing-kuring";
    private static final float[] VECTOR = {1.0f, 0.0f};

    // Pin the deployed 0.5.4 image to exercise its v1 API.
    private static final DockerImageName CHROMA_IMAGE = DockerImageName.parse(
            "chromadb/chroma@sha256:2bba45cabfb99c6ad24d91afb4542552b903be380a00d253f3378a539476b4a2");

    @Container
    private static final ChromaDBContainer chroma = new ChromaDBContainer(CHROMA_IMAGE, false)
            .withEnv("CHROMA_SERVER_AUTHN_PROVIDER", "chromadb.auth.token_authn.TokenAuthenticationServerProvider")
            .withEnv("CHROMA_SERVER_AUTHN_CREDENTIALS", TOKEN)
            .withEnv("ANONYMIZED_TELEMETRY", "FALSE");

    @Test
    void readsExistingDocumentsAndWritesToTheSameAuthenticatedCollection() {
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        RestClient legacy = RestClient.builder()
                .requestFactory(new JdkClientHttpRequestFactory(http))
                .baseUrl(chroma.getEndpoint() + "/api/v1")
                .defaultHeaders(headers -> headers.setBearerAuth(TOKEN))
                .build();
        JsonNode collection = legacy.post().uri("/collections")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("name", COLLECTION))
                .retrieve().body(JsonNode.class);
        String collectionId = collection.required("id").asText();
        legacy.post().uri("/collections/{id}/add", collectionId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("ids", List.of("existing"), "documents", List.of("existing notice"),
                        "embeddings", List.of(VECTOR)))
                .retrieve().toBodilessEntity();

        EmbeddingModel embeddings = mock(EmbeddingModel.class);
        when(embeddings.embed(anyString())).thenReturn(VECTOR);
        when(embeddings.embed(anyList(), any(), any())).thenReturn(List.of(VECTOR));
        new ApplicationContextRunner()
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("prod"))
                .withBean(EmbeddingModel.class, () -> embeddings)
                .withBean(ObjectMapper.class, () -> new ObjectMapper())
                .withBean(RestClient.Builder.class, RestClient::builder)
                .withUserConfiguration(ChromaConfiguration.class)
                .withPropertyValues(
                        "spring.ai.vectorstore.chroma.client.host=http://" + chroma.getHost(),
                        "spring.ai.vectorstore.chroma.client.port=" + chroma.getFirstMappedPort(),
                        "spring.ai.vectorstore.chroma.client.key-token=" + TOKEN,
                        "spring.ai.vectorstore.chroma.store.collection-name=" + COLLECTION)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    ChromaVectorStore store = context.getBean(ChromaVectorStore.class);
                    ChromaVectorStoreAdapter adapter = new ChromaVectorStoreAdapter(store);
                    assertThat(adapter.findSimilarityContents("notice")).containsExactly("existing notice");
                    store.add(List.of(new Document("new notice", Map.of("category", "test"))));
                    assertThat(adapter.findSimilarityContents("notice"))
                            .containsExactlyInAnyOrder("existing notice", "new notice");
                });
    }
}
