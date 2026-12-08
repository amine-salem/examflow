package tn.examflow.exam.common;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Turns on {@code @Scheduled}, which Spring Boot does not enable on its own.
 *
 * <p>Its own class rather than an annotation on {@code ExamServiceApplication}: scheduling is a
 * capability this service happens to need for {@code SubmissionExpiryJob}, and keeping it here
 * means a test or a profile can exclude it without touching the application class every member
 * reads.
 *
 * <p>There are two scheduled jobs: {@link tn.examflow.exam.submission.SubmissionExpiryJob} and
 * {@code GradePublicationJob}. That is why the default scheduler is not good enough. Spring's
 * default {@code TaskScheduler} has a pool of <strong>one</strong>, so the two jobs queue behind
 * each other - and grade publication is the slow one: it takes up to 50 rows per sweep and each
 * SOAP publish costs two attempts plus backoff, about six seconds, whenever the registrar is
 * unreachable. One such sweep can hold the single thread for minutes, during which no submission
 * expires and nobody is graded at all. A pool of two keeps the jobs independent.
 *
 * <p>Two is enough, and more would be wrong: {@code fixedDelay} still serialises each job against
 * itself, so a second concurrent sweep of the same job can never happen and would only contend
 * for the same rows.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {

    @Bean
    public TaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("examflow-sched-");
        // Let a sweep in flight finish rather than killing it mid-SOAP-call on shutdown.
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(10);
        return scheduler;
    }
}
