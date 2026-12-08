package tn.examflow.simulator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Entry point after Spring boots: parse {@code --exam-id}, {@code --students},
 * {@code --cheaters}, then run fake students in parallel.
 *
 * <p>Student ids are {@code S101}, {@code S102}, … (seeded eligible students).
 * The first {@code cheaters} of them are cheaters.
 */
@Component
public class SimulatorRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SimulatorRunner.class);

    private final GatewayClient gatewayClient;
    private final LiveExamSession liveExamSession;

    public SimulatorRunner(GatewayClient gatewayClient, LiveExamSession liveExamSession) {
        this.gatewayClient = gatewayClient;
        this.liveExamSession = liveExamSession;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        String examId = required(args, "exam-id");
        int students = intOption(args, "students", 3);
        int cheaters = intOption(args, "cheaters", 1);

        if (students < 1 || students > 99) {
            throw new IllegalArgumentException("--students must be between 1 and 99");
        }
        if (cheaters < 0 || cheaters > students) {
            throw new IllegalArgumentException("--cheaters must be between 0 and --students");
        }

        log.info("simulator examId={} students={} cheaters={}", examId, students, cheaters);

        AtomicBoolean running = new AtomicBoolean(true);
        ExecutorService pool = Executors.newFixedThreadPool(students);
        List<Future<?>> futures = new ArrayList<>(students);

        for (int i = 0; i < students; i++) {
            String studentId = "S" + (101 + i);
            boolean cheater = i < cheaters;
            StudentActor actor = new StudentActor(
                    examId,
                    studentId,
                    new StudentActivityPlan(cheater),
                    gatewayClient,
                    liveExamSession,
                    running);
            futures.add(pool.submit(actor));
        }

        try {
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            running.set(false);
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    private static String required(ApplicationArguments args, String name) {
        List<String> values = args.getOptionValues(name);
        if (values == null || values.isEmpty() || values.get(0).isBlank()) {
            throw new IllegalArgumentException("missing required --" + name + "=...");
        }
        return values.get(0).trim();
    }

    private static int intOption(ApplicationArguments args, String name, int defaultValue) {
        List<String> values = args.getOptionValues(name);
        if (values == null || values.isEmpty()) {
            return defaultValue;
        }
        return Integer.parseInt(values.get(0).trim());
    }
}
