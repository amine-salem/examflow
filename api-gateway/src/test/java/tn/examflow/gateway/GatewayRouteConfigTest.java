package tn.examflow.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPatternParser;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * The gateway's live-stream routes are correct only by virtue of two things that
 * neither the compiler nor a running gateway will complain about: their position
 * above the {@code /api/v1/**} catch-all, and a metadata value that has to be a bare
 * number. Get either wrong and everything still works except streams longer than ten
 * seconds - the hardest class of bug to notice before a demo, because the failure is
 * indistinguishable from a student's wifi dropping.
 *
 * <p>Nothing boots here. The suite is unit-tests-only (no Docker, no
 * {@code @SpringBootTest}), so the invariants are read straight out of the same
 * application.yml the running gateway loads, in the spirit of
 * {@code AnswerCollectionMappingTest} in exam-service.
 */
@DisplayName("api-gateway route configuration")
@SuppressWarnings("unchecked")
class GatewayRouteConfigTest {

    private static final String SESSION_STREAM = "/api/v1/sessions/S-1/events";
    private static final String EXAM_STREAM = "/api/v1/exams/E-1/events";
    private static final String CATCH_ALL_ID = "exam-service";

    private static List<Map<String, Object>> routes;
    private static Map<String, Object> httpClient;

    @BeforeAll
    static void loadTheConfigTheGatewayActuallyLoads() throws Exception {
        Map<String, Object> root;
        try (InputStream in = GatewayRouteConfigTest.class.getResourceAsStream("/application.yml")) {
            assertThat(in).as("application.yml must be on the classpath").isNotNull();
            // SafeConstructor: maps, lists and scalars only. The LoaderOptions argument
            // is not optional - SnakeYAML 2.x dropped the no-arg constructor, so a 1.x
            // snippet copied from the web will not compile.
            root = new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
        }
        // Identity guard, not decoration: a src/test/resources/application.yml added
        // later would shadow the real file, and every assertion below would then pass
        // against config the gateway never sees.
        assertThat(at(root, "spring", "application", "name")).isEqualTo("api-gateway");

        routes = (List<Map<String, Object>>) at(root, "spring", "cloud", "gateway", "routes");
        httpClient = (Map<String, Object>) at(root, "spring", "cloud", "gateway", "httpclient");
    }

    @Test
    @DisplayName("a live-stream path resolves to its own route, not to the catch-all")
    void liveStreamPathsWinOverTheCatchAll() {
        assertThat(firstRouteMatching(SESSION_STREAM)).isEqualTo("exam-service-session-events");
        assertThat(firstRouteMatching(EXAM_STREAM)).isEqualTo("exam-service-exam-events");

        // The order only matters because the catch-all matches these paths too. Assert
        // that, so the test cannot pass for the wrong reason: if someone narrowed
        // /api/v1/**, ordering would stop mattering and green would mean nothing.
        assertThat(matches(CATCH_ALL_ID, SESSION_STREAM)).isTrue();
        assertThat(matches(CATCH_ALL_ID, EXAM_STREAM)).isTrue();

        assertThat(routes.indexOf(route(CATCH_ALL_ID)))
                .as("any route declared after /api/v1/** is dead config")
                .isEqualTo(routes.size() - 1);
    }

    @Test
    @DisplayName("both live-stream routes disable the response timeout")
    void liveStreamRoutesCarryBareMinusOne() {
        for (String id : List.of("exam-service-session-events", "exam-service-exam-events")) {
            Object metadata = route(id).get("metadata");
            assertThat(metadata).as("%s needs a metadata map", id).isInstanceOf(Map.class);
            assertThat(((Map<String, Object>) metadata).get("response-timeout"))
                    .as("%s: read as raw millis via Long.parseLong, never through the Duration "
                            + "converter - '-1s' throws, the filter swallows it, and the 10s "
                            + "global silently applies instead", id)
                    .isInstanceOf(Integer.class)
                    .isEqualTo(-1);
        }
    }

    @Test
    @DisplayName("the global timeouts are spelled in the units they bind to")
    void globalTimeoutsBindAsIntended() {
        assertThat(httpClient.get("response-timeout"))
                .as("a Duration, so it needs a unit - and it must never be 0s, which binds to a "
                        + "non-null Duration.ZERO that really does get applied to every route")
                .isEqualTo("10s");
        assertThat(httpClient.get("connect-timeout"))
                .as("an Integer of millis, not a Duration")
                .isEqualTo(2000);
    }

    // --- helpers -------------------------------------------------------------

    private static Object at(Map<String, Object> root, String... keys) {
        Object node = root;
        for (String key : keys) {
            assertThat(node).as("missing node before '%s' in %s", key, Arrays.toString(keys))
                    .isInstanceOf(Map.class);
            node = ((Map<String, Object>) node).get(key);
        }
        return node;
    }

    private static Map<String, Object> route(String id) {
        return routes.stream().filter(r -> id.equals(r.get("id"))).findFirst()
                .orElseThrow(() -> new AssertionError("no route with id " + id));
    }

    /** Declaration order is routing order, so the first match is the route that serves it. */
    private static String firstRouteMatching(String requestPath) {
        return routes.stream()
                .filter(r -> matchesAny(pathPatterns(r), requestPath))
                .findFirst()
                .map(r -> (String) r.get("id"))
                .orElseThrow(() -> new AssertionError("no route matches " + requestPath));
    }

    private static boolean matches(String id, String requestPath) {
        return matchesAny(pathPatterns(route(id)), requestPath);
    }

    /**
     * The same parser PathRoutePredicateFactory uses, so a pattern means here exactly
     * what it will mean in the running gateway.
     */
    private static boolean matchesAny(List<String> patterns, String requestPath) {
        PathContainer path = PathContainer.parsePath(requestPath);
        PathPatternParser parser = new PathPatternParser();
        return patterns.stream().anyMatch(p -> parser.parse(p).matches(path));
    }

    private static List<String> pathPatterns(Map<String, Object> route) {
        return ((List<String>) route.get("predicates")).stream()
                .filter(p -> p.startsWith("Path="))
                .flatMap(p -> Arrays.stream(p.substring("Path=".length()).split(",")))
                .map(String::trim)
                .toList();
    }
}
