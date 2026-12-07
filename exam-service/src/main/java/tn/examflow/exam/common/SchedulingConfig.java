package tn.examflow.exam.common;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on {@code @Scheduled}, which Spring Boot does not enable on its own.
 *
 * <p>Its own class rather than an annotation on {@code ExamServiceApplication}: scheduling is a
 * capability this service happens to need for {@code SubmissionExpiryJob}, and keeping it here
 * means a test or a profile can exclude it without touching the application class every member
 * reads.
 *
 * <p>The only scheduled work in exam-service is
 * {@link tn.examflow.exam.submission.SubmissionExpiryJob}. The default single-threaded scheduler
 * is right for it: one sweep at a time is exactly what {@code fixedDelay} promises, and a second
 * concurrent sweep would only contend for the same rows.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
