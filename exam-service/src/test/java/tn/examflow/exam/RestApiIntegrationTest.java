package tn.examflow.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tn.examflow.exam.port.fake.FakeSessionPort;

/**
 * The REST integration test plan section 7 requires: {@code @SpringBootTest} + MockMvc +
 * Testcontainers PostgreSQL, covering 201 with a {@code Location}, a 400 as
 * {@code problem+json}, a 404, a 409 when the exam is not editable, a 204 for a saved answer,
 * and a 409 for an answer after {@code endsAt}.
 *
 * <p><b>Why it is worth more than the 169 unit tests around it.</b> Those run with no Spring
 * context and no database, so three whole layers were never exercised by the build: Flyway
 * against a real PostgreSQL, Hibernate's {@code ddl-auto: validate} comparing the mappings to
 * what Flyway built, and content negotiation. All three have already produced real defects -
 * {@code AnswerCollectionMappingTest} exists because a swapped pair of join columns passed 134
 * unit tests and then returned 500 on the first saved answer. This is the first thing in
 * {@code mvn verify} that would have caught it from the outside.
 *
 * <h2>Four decisions a reviewer should not quietly undo</h2>
 *
 * <p><b>The class name ends in {@code Test}, not {@code IT}.</b> No {@code maven-failsafe-plugin}
 * is configured in this pom, so a class named {@code ...IT} is compiled and never run -
 * {@code mvn verify} would stay green while this file proved nothing.
 *
 * <p><b>{@code @ActiveProfiles("fake")} is load-bearing.</b> {@code EligibilityPort} has no
 * implementation outside the fakes - there is no registrar SOAP adapter in the tree - so without
 * a fake profile the context cannot start at all. {@code fake} is a profile group that pulls in
 * both {@code fake-registrar} and {@code fake-session}, which is what keeps this test off the
 * network: no gRPC channel to session-service, no SOAP endpoint. It also supplies the
 * {@code spring.datasource.password} default that the base configuration deliberately omits.
 *
 * <p><b>The expiry job is parked, not excluded.</b> {@code SubmissionExpiryJob} sweeps every five
 * seconds and would flip an {@code IN_PROGRESS} row to {@code EXPIRED} between the moment this
 * test advances the clock and the moment it sends the late answer - turning a 409 into a 404 at
 * random. Pushing {@code examflow.expiry.fixed-delay-ms} out to a day leaves the scheduler, the
 * job bean and {@code SchedulingConfig} all genuinely wired, so the context under test is still
 * the real one; excluding the configuration would quietly stop proving that it boots.
 *
 * <p><b>The clock bean is called {@code testClock}, not {@code clock}.</b>
 * {@code common/ClockConfig} already defines a bean named {@code clock}, and bean-definition
 * overriding is off by default, so a second {@code clock()} fails the context with
 * {@code BeanDefinitionOverrideException}. A different name plus {@code @Primary} wins the
 * injection without overriding anything.
 */
@SpringBootTest(properties = {
        // See the class javadoc: a day, so exactly one sweep runs just after startup against a
        // freshly migrated database, where it is a guaranteed no-op.
        "examflow.expiry.fixed-delay-ms=86400000"
})
@AutoConfigureMockMvc
@ActiveProfiles("fake")
@Testcontainers
@DisplayName("REST API, against a real PostgreSQL")
class RestApiIntegrationTest {

    /**
     * {@code postgres:16-alpine} deliberately matches {@code docker-compose.yml}'s
     * {@code exam-db}: a migration that applies here must apply there.
     *
     * <p>{@code @ServiceConnection} replaces the whole {@code spring.datasource} block,
     * including the password with no default, so no property is restated in two places.
     * Static, so one container serves every test in the class.
     */
    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final Instant T0 = Instant.parse("2026-12-08T09:00:00Z");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired FakeSessionPort sessions;

    @BeforeEach
    void resetTime() {
        clock.set(T0);
        // The fake keeps sessions in a map for the life of the context and refuses a second
        // session for the same (exam, student) pair. Each test makes its own exam, so this is
        // belt and braces - but a leaked session would otherwise surface as a confusing 409.
        sessions.reset();
    }

    /* ------------------------------------------------------------------ exams: 201 and 400 */

    @Nested
    @DisplayName("POST /exams")
    class CreateExam {

        @Test
        @DisplayName("201 with a relative Location and a computed status")
        void createsAnExam() throws Exception {
            MvcResult result = mvc.perform(post("/exams")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(examBody(Duration.ofMinutes(1), Duration.ofHours(3), 90)))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(201);

            JsonNode body = json.readTree(result.getResponse().getContentAsString());
            String id = body.get("id").asText();
            assertThat(UUID.fromString(id)).isNotNull();

            // Relative, not absolute: the same body is served through the gateway on 8080 and
            // directly on 8081, so an absolute host would be wrong in one of the two.
            String location = result.getResponse().getHeader("Location");
            assertThat(location).isNotNull().endsWith("/exams/" + id);
            assertThat(location).doesNotStartWith("http");

            // Computed from the dates, never stored (decision 3). opensAt is a minute out.
            assertThat(body.get("status").asText()).isEqualTo("PLANNED");
            assertThat(body.get("questions")).isEmpty();
        }

        @Test
        @DisplayName("400 as application/problem+json with code VALIDATION_FAILED")
        void rejectsAWindowThatEndsBeforeItOpens() throws Exception {
            String bad = json.writeValueAsString(java.util.Map.of(
                    "title", "Broken window",
                    "courseCode", "SOA101",
                    "opensAt", T0.plus(Duration.ofHours(3)).toString(),
                    "closesAt", T0.plus(Duration.ofMinutes(1)).toString(),
                    "durationMinutes", 90));

            MvcResult result = mvc.perform(post("/exams")
                    .contentType(MediaType.APPLICATION_JSON).content(bad)).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            // The content type is the point. ApiExceptionHandler sets it on the ResponseEntity
            // explicitly instead of relying on negotiation, and no unit test can prove that.
            assertThat(result.getResponse().getContentType())
                    .startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            assertThat(codeOf(result)).isEqualTo("VALIDATION_FAILED");
        }

        @Test
        @DisplayName("400 when opensAt is in the past - the half of the rule that needs a clock")
        void rejectsAPastOpening() throws Exception {
            MvcResult result = mvc.perform(post("/exams")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(examBody(Duration.ofMinutes(-5), Duration.ofHours(3), 90)))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(codeOf(result)).isEqualTo("VALIDATION_FAILED");
        }
    }

    /* ------------------------------------------------------------------- exams: 404 and 409 */

    @Nested
    @DisplayName("reading and editing an exam")
    class ReadAndEdit {

        @Test
        @DisplayName("404 EXAM_NOT_FOUND for an id that does not exist")
        void unknownExam() throws Exception {
            MvcResult result = mvc.perform(get("/exams/" + UUID.randomUUID())).andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(404);
            assertThat(result.getResponse().getContentType())
                    .startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            assertThat(codeOf(result)).isEqualTo("EXAM_NOT_FOUND");
        }

        @Test
        @DisplayName("409 EXAM_NOT_EDITABLE once the exam has opened")
        void cannotEditAnOpenExam() throws Exception {
            String id = createExam(Duration.ofMinutes(1), Duration.ofHours(3), 90);

            // Nothing about the row changes; only the clock moves. That is decision 3 in
            // action - status is derived, so time alone makes the exam uneditable.
            clock.advance(Duration.ofMinutes(2));
            assertThat(statusOf(id)).isEqualTo("OPEN");

            MvcResult result = mvc.perform(put("/exams/" + id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(examBody(Duration.ofHours(1), Duration.ofHours(4), 90)))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(codeOf(result)).isEqualTo("EXAM_NOT_EDITABLE");
        }

        @Test
        @DisplayName("a question's correct choices never reach the response")
        void answerKeysAreNeverSerialised() throws Exception {
            String id = createExam(Duration.ofMinutes(1), Duration.ofHours(3), 90);
            addSingleChoiceQuestion(id);
            addShortQuestion(id);

            String body = mvc.perform(get("/exams/" + id)).andReturn()
                    .getResponse().getContentAsString();

            // Section 7's "Done when": GET /exams/{id} never contains correct answers. Checked
            // on the raw string rather than the parsed tree, so a nested or renamed field
            // cannot slip past.
            assertThat(body).doesNotContain("correct")
                    .doesNotContain("acceptedAnswers")
                    .doesNotContain("Ports and adapters");
        }
    }

    /* ----------------------------------------------------------------- answers: 204 and 409 */

    @Nested
    @DisplayName("saving an answer")
    class SavingAnswers {

        @Test
        @DisplayName("204, including the empty selection that means \"answered, nothing chosen\"")
        void savesAnAnswer() throws Exception {
            Sitting s = startSitting();

            mvc.perform(put("/sessions/" + s.sid + "/answers/" + s.questionId)
                            .header("X-Student-Id", "S001")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"choiceIds\":[\"" + s.choiceId + "\"]}"))
                    .andExpect(r -> assertThat(r.getResponse().getStatus()).isEqualTo(204));

            // Upsert: sending it again replaces the previous answer. The empty array is a real
            // row in answer with no answer_choice children, not a delete.
            mvc.perform(put("/sessions/" + s.sid + "/answers/" + s.questionId)
                            .header("X-Student-Id", "S001")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"choiceIds\":[]}"))
                    .andExpect(r -> assertThat(r.getResponse().getStatus()).isEqualTo(204));
        }

        @Test
        @DisplayName("409 SESSION_CLOSED once endsAt plus the 2s grace has passed")
        void refusesAnAnswerAfterTheWindow() throws Exception {
            Sitting s = startSitting();

            // Past endsAt AND past Submission.ANSWER_GRACE. No sleeping: the clock is ours,
            // and the expiry sweep is parked, so the only thing that changed is the time.
            clock.set(s.endsAt.plus(Duration.ofSeconds(3)));

            MvcResult result = mvc.perform(put("/sessions/" + s.sid + "/answers/" + s.questionId)
                            .header("X-Student-Id", "S001")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"choiceIds\":[\"" + s.choiceId + "\"]}"))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(codeOf(result)).isEqualTo("SESSION_CLOSED");
        }

        @Test
        @DisplayName("403 NOT_SESSION_OWNER for another student's session")
        void refusesAnotherStudentsSession() throws Exception {
            Sitting s = startSitting();

            MvcResult result = mvc.perform(put("/sessions/" + s.sid + "/answers/" + s.questionId)
                            .header("X-Student-Id", "S009")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"choiceIds\":[]}"))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(403);
            assertThat(codeOf(result)).isEqualTo("NOT_SESSION_OWNER");
        }
    }

    /* ------------------------------------------------------------ the one negotiation check */

    @Nested
    @DisplayName("the live stream's error responses")
    class StreamErrors {

        /**
         * The single most valuable assertion in this file, and the only one that needs a real
         * request to exist at all.
         *
         * <p>A browser's {@code EventSource} sends {@code Accept: text/event-stream}. Spring's
         * content negotiation would then refuse to write a JSON error body and answer 406,
         * hiding the 403 the contract requires. Every handler in {@code ApiExceptionHandler}
         * sets {@code application/problem+json} on the {@code ResponseEntity} explicitly to
         * short-circuit that. Remove those content types and this test fails; nothing else in
         * the build would notice.
         */
        @Test
        @DisplayName("403 problem+json, not 406, when the client only accepts text/event-stream")
        void errorsSurviveEventStreamNegotiation() throws Exception {
            Sitting s = startSitting();

            MvcResult result = mvc.perform(get("/sessions/" + s.sid + "/events")
                            .param("studentId", "S009")
                            .accept(MediaType.TEXT_EVENT_STREAM))
                    .andReturn();

            assertThat(result.getResponse().getStatus())
                    .as("406 here would mean a browser sees no error code at all")
                    .isEqualTo(403);
            assertThat(result.getResponse().getContentType())
                    .startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            assertThat(codeOf(result)).isEqualTo("NOT_SESSION_OWNER");
        }

        @Test
        @DisplayName("404 SESSION_NOT_FOUND for a session nobody owns")
        void unknownSession() throws Exception {
            MvcResult result = mvc.perform(get("/sessions/" + UUID.randomUUID() + "/events")
                            .param("studentId", "S001")
                            .accept(MediaType.TEXT_EVENT_STREAM))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(404);
            assertThat(codeOf(result)).isEqualTo("SESSION_NOT_FOUND");
        }
    }

    /**
     * What an endpoint that does not exist must look like - the one group here that guards a
     * promise made to a <i>client</i> rather than to the contract.
     *
     * <p>Two of the twelve operations in section 6.2 are not written yet (section 10 items 6 and
     * 7, owner Raid), so the web page has to feature-detect them. It can only do that if an
     * unmapped path answers <b>404 without a {@code code}</b>: a 404 <i>carrying</i> a code means
     * "the endpoint exists, the exam does not", and the absence of one means "not deployed yet".
     *
     * <p>This group exists because that distinction was broken. {@code ApiExceptionHandler} does
     * not extend {@code ResponseEntityExceptionHandler} (deliberately - see its javadoc), so
     * nothing pre-mapped Spring's own exceptions and {@code NoResourceFoundException} fell into
     * the catch-all: <b>every unmapped URL in the service answered 500</b>, indistinguishable
     * from a real fault, with a stack trace logged per request. Nothing in the build noticed,
     * because no unit test can - MockMvc here is the cheapest thing that can.
     */
    @Nested
    @DisplayName("paths no controller claims")
    class UnmappedPaths {

        /**
         * The regression test for the {@code ErrorResponse} branch in
         * {@code ApiExceptionHandler}. Every unmapped URL used to fall into the catch-all and
         * answer 500 with a stack trace in the log. Both pages depend on the distinction this
         * asserts: a 404 <i>with</i> a code means "no such thing", a 404 <i>without</i> one
         * means "no endpoint is mapped here".
         *
         * <p>It deliberately uses a path no controller will ever claim. The two endpoints that
         * used to be tested here - the teacher stream and the activity batch - are deployed as
         * of PRs #27, so they are now covered by {@code LiveEndpoints} below.
         */
        @Test
        @DisplayName("404 without a code, not 500, for a path no controller claims")
        void genuinelyUnmappedPathIs404WithoutACode() throws Exception {
            MvcResult result = mvc.perform(get("/no-such-endpoint")).andReturn();

            assertThat(result.getResponse().getStatus())
                    .as("500 here tells the page the service is broken, not that the "
                            + "endpoint is missing")
                    .isEqualTo(404);
            assertThat(result.getResponse().getContentType())
                    .startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            assertThat(json.readTree(result.getResponse().getContentAsString()).has("code"))
                    .as("an unmapped 404 must not borrow a domain code: no endpoint, no code")
                    .isFalse();
        }

        /**
         * The other half of the same fix: a path that <i>is</i> mapped, for a method that is not.
         * Covered because {@code HttpRequestMethodNotSupportedException} reached the catch-all by
         * the same route, and 405 is the status Spring already knew.
         *
         * <p>It targets the <b>collection</b> path, which is mapped for {@code POST} alone.
         * {@code /exams/{id}} would be the obvious choice and is the wrong one: that path also
         * carries {@code @DeleteMapping}, so the request succeeds with a 204 - and deletes the
         * exam. Asserting 405 there passed for no reason anyone would want.
         */
        @Test
        @DisplayName("405, not 500, for a method the mapped path does not support")
        void wrongMethodOnAMappedPath() throws Exception {
            MvcResult result = mvc.perform(delete("/exams")).andReturn();

            assertThat(result.getResponse().getStatus())
                    .as("the path is mapped for POST only, so Spring knows this is a 405")
                    .isEqualTo(405);
        }
    }

    /* --------------------------------------------------------------------------- fixtures */

    /** One student sitting one exam, with a question to answer. */
    private record Sitting(String examId, String sid, String questionId, String choiceId,
                           Instant endsAt) { }

    /**
     * Create an exam that is open, add a QCM question, and start it as S001.
     *
     * <p>The clock is what opens the exam: {@code opensAt} must be in the future when the exam
     * is created, so there is no way to make a freshly created exam {@code OPEN} other than
     * moving time forward.
     */
    private Sitting startSitting() throws Exception {
        String examId = createExam(Duration.ofMinutes(1), Duration.ofHours(3), 30);
        JsonNode question = addSingleChoiceQuestion(examId);
        clock.advance(Duration.ofMinutes(2));

        MvcResult started = mvc.perform(post("/exams/" + examId + "/start")
                .header("X-Student-Id", "S001")).andReturn();
        assertThat(started.getResponse().getStatus())
                .as("start should succeed once the exam is open")
                .isEqualTo(201);

        JsonNode body = json.readTree(started.getResponse().getContentAsString());
        String sid = body.get("sessionId").asText();
        assertThat(started.getResponse().getHeader("Location")).endsWith("/sessions/" + sid);

        return new Sitting(examId, sid,
                question.get("id").asText(),
                question.get("choices").get(0).get("id").asText(),
                Instant.parse(body.get("endsAt").asText()));
    }

    private String createExam(Duration opensIn, Duration closesIn, int durationMinutes)
            throws Exception {
        MvcResult result = mvc.perform(post("/exams")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(examBody(opensIn, closesIn, durationMinutes)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return json.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String examBody(Duration opensIn, Duration closesIn, int durationMinutes)
            throws Exception {
        Instant now = clock.instant();
        return json.writeValueAsString(java.util.Map.of(
                "title", "Architectures Orientees Services",
                "courseCode", "SOA101",
                "opensAt", now.plus(opensIn).toString(),
                "closesAt", now.plus(closesIn).toString(),
                "durationMinutes", durationMinutes));
    }

    private JsonNode addSingleChoiceQuestion(String examId) throws Exception {
        String body = json.writeValueAsString(java.util.Map.of(
                "type", "QCM_SINGLE",
                "text", "Which of these is a goal of SOA?",
                "points", 2,
                "choices", java.util.List.of(
                        java.util.Map.of("label", "Loose coupling", "correct", true),
                        java.util.Map.of("label", "Tight coupling", "correct", false))));
        MvcResult result = mvc.perform(post("/exams/" + examId + "/questions")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return json.readTree(result.getResponse().getContentAsString());
    }

    private void addShortQuestion(String examId) throws Exception {
        String body = json.writeValueAsString(java.util.Map.of(
                "type", "SHORT",
                "text", "Which pattern isolates a service from its dependencies?",
                "points", 2,
                "acceptedAnswers", java.util.List.of("Ports and adapters", "hexagonal")));
        mvc.perform(post("/exams/" + examId + "/questions")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(r -> assertThat(r.getResponse().getStatus()).isEqualTo(201));
    }

    private String statusOf(String examId) throws Exception {
        return json.readTree(mvc.perform(get("/exams/" + examId)).andReturn()
                .getResponse().getContentAsString()).get("status").asText();
    }

    /** The {@code code} property every error in {@code contracts/errors.md} carries. */
    /**
     * The two endpoints Raid added in PR #27, and the corrections they needed.
     *
     * <p>Both were asserted as "not deployed" until today. The teacher-stream case below is the
     * one worth keeping: as merged, the controller opened the stream without checking the exam
     * existed, so a mistyped id produced a silent, permanently empty 200 - and
     * {@code contracts/errors.md} requires {@code EXAM_NOT_FOUND} there. The happy path of both
     * streams is proven in the browser against the real stack, not here: MockMvc would have to
     * hold a two-hour emitter open to see it.
     */
    @Nested
    @DisplayName("live endpoints (PR #27)")
    class LiveEndpoints {

        @Test
        @DisplayName("404 EXAM_NOT_FOUND, with a code, for a teacher stream on an unknown exam")
        void teacherStreamRejectsAnUnknownExam() throws Exception {
            MvcResult result = mvc.perform(get("/exams/" + UUID.randomUUID() + "/events")
                            .accept(MediaType.TEXT_EVENT_STREAM))
                    .andReturn();

            assertThat(result.getResponse().getStatus())
                    .as("a silent empty 200 stream is the worst failure to hit during a demo")
                    .isEqualTo(404);
            assertThat(result.getResponse().getContentType())
                    .startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            assertThat(codeOf(result))
                    .as("the page tells a real unknown exam from an unmapped path by this code")
                    .isEqualTo("EXAM_NOT_FOUND");
        }

        @Test
        @DisplayName("204 for a batch of activity events on one's own sitting")
        void activityAcceptsABatch() throws Exception {
            Sitting s = startSitting();

            MvcResult result = mvc.perform(post("/sessions/" + s.sid + "/activity")
                            .header("X-Student-Id", "S001")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"events\":[{\"type\":\"TAB_HIDDEN\","
                                    + "\"at\":\"2026-12-08T10:00:00Z\"},"
                                    + "{\"type\":\"PASTE\","
                                    + "\"at\":\"2026-12-08T10:00:01Z\"}]}"))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(204);
        }

        @Test
        @DisplayName("400 VALIDATION_FAILED for an empty batch")
        void activityRejectsAnEmptyBatch() throws Exception {
            Sitting s = startSitting();

            MvcResult result = mvc.perform(post("/sessions/" + s.sid + "/activity")
                            .header("X-Student-Id", "S001")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"events\":[]}"))
                    .andReturn();

            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(codeOf(result)).isEqualTo("VALIDATION_FAILED");
        }

        @Test
        @DisplayName("403 NOT_SESSION_OWNER when another student reports activity")
        void activityRejectsAnotherStudent() throws Exception {
            Sitting s = startSitting();

            MvcResult result = mvc.perform(post("/sessions/" + s.sid + "/activity")
                            .header("X-Student-Id", "S009")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"events\":[{\"type\":\"HEARTBEAT\","
                                    + "\"at\":\"2026-12-08T10:00:00Z\"}]}"))
                    .andReturn();

            assertThat(result.getResponse().getStatus())
                    .as("ownership is checked locally, before anything is forwarded")
                    .isEqualTo(403);
            assertThat(codeOf(result)).isEqualTo("NOT_SESSION_OWNER");
        }
    }

    private String codeOf(MvcResult result) throws Exception {
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        assertThat(body.hasNonNull("code"))
                .as("every error must carry a code [contracts/errors.md]: %s", body)
                .isTrue();
        return body.get("code").asText();
    }

    /* ------------------------------------------------------------------- the movable clock */

    @TestConfiguration
    static class TimeConfig {
        /**
         * Named {@code testClock} on purpose - see the class javadoc. {@code @Primary} wins the
         * injection for every constructor that takes a {@code Clock}, and because each of them
         * calls {@code Instant.now(clock)} per invocation (CLAUDE.md requires it), moving this
         * forward is visible service-wide at once.
         */
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(T0);
        }
    }

    /** A {@link Clock} the test can move. Thread-safe because MockMvc and the scheduler share it. */
    static final class MutableClock extends Clock {

        private final AtomicReference<Instant> now;

        MutableClock(Instant start) {
            this.now = new AtomicReference<>(start);
        }

        void set(Instant instant) {
            now.set(instant);
        }

        void advance(Duration by) {
            now.updateAndGet(current -> current.plus(by));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;    // always UTC [section 6.9]
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }
}
