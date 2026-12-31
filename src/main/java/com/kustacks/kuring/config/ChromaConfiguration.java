package com.kustacks.kuring.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chroma.vectorstore.ChromaApi;
import org.springframework.ai.chroma.vectorstore.ChromaVectorStore;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.support.HttpRequestWrapper;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.http.HttpClient;

@Configuration(proxyBeanMethods = false)
@Profile("prod | local")
public class ChromaConfiguration {

    private static final String TENANT = "default_tenant";
    private static final String DATABASE = "default_database";
    private static final String COLLECTIONS_V2 = "/api/v2/tenants/" + TENANT + "/databases/" + DATABASE + "/collections/";

    @Bean
    ChromaVectorStore chromaVectorStore(
            EmbeddingModel embeddingModel,
            RestClient.Builder restClientBuilder,
            ObjectMapper objectMapper,
            @Value("${spring.ai.vectorstore.chroma.client.host:http://localhost}") String host,
            @Value("${spring.ai.vectorstore.chroma.client.port:8000}") int port,
            @Value("${spring.ai.vectorstore.chroma.client.key-token:}") String keyToken,
            @Value("${spring.ai.vectorstore.chroma.store.collection-name}") String collectionName) {
        // Chroma 0.5.4 uses v1 collection routes; the GA client sends compatible collection payloads to v2.
        // The legacy Uvicorn server does not handle cleartext HTTP/2 upgrades.
        HttpClient httpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        restClientBuilder.requestFactory(new JdkClientHttpRequestFactory(httpClient));
        restClientBuilder.requestInterceptor((request, body, execution) ->
                execution.execute(new HttpRequestWrapper(request) {
                    @Override
                    public URI getURI() {
                        return legacyCollectionUri(request.getURI());
                    }
                }, body));
        ChromaApi api = ChromaApi.builder()
                .baseUrl(host + ":" + port)
                .restClientBuilder(restClientBuilder)
                .objectMapper(objectMapper)
                .build()
                .withKeyToken(keyToken);

        return ChromaVectorStore.builder(api, embeddingModel)
                .tenantName(TENANT)
                .databaseName(DATABASE)
                .collectionName(collectionName)
                .initializeSchema(false)
                .build();
    }

    private static URI legacyCollectionUri(URI uri) {
        String path = uri.getRawPath();
        if (!path.startsWith(COLLECTIONS_V2)) {
            throw new IllegalArgumentException("Unsupported Chroma v1 operation: " + path);
        }
        return UriComponentsBuilder.fromUri(uri)
                .replacePath("/api/v1/collections/" + path.substring(COLLECTIONS_V2.length()))
                .build(true)
                .toUri();
    }
}
