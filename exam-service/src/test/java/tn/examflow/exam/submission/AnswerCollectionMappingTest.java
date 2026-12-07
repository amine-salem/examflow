package tn.examflow.exam.submission;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.hibernate.boot.Metadata;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.mapping.Column;
import org.hibernate.mapping.PersistentClass;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Guards the one mapping mistake in this service that no other test can see.
 *
 * <p>{@code answer_choice} joins back to {@code answer} on two columns, and a multi-column
 * {@code joinColumns} list is matched <b>positionally</b> against the owner's key columns - not by
 * the names written in it. Hibernate 6 also orders an embeddable's attributes alphabetically, so
 * {@link AnswerId}'s key reads {@code (question_id, submission_id)} although the class declares
 * {@code submissionId} first. Drop the {@code referencedColumnName} values from
 * {@link Answer#getChoiceIds()} and the pair binds swapped: every QCM answer inserts the question
 * id into {@code submission_id} and dies on {@code fk_answer_choice_answer}.
 *
 * <p>Nothing else in the build catches that. {@code ddl-auto: validate} compares names and types
 * only, and both columns are {@code uuid}, so a swap is invisible to it; the service starts
 * cleanly and fails on the first saved answer instead. It cost a live 500 once, which is why the
 * invariant is pinned here rather than left to a manual check.
 *
 * <p>No database is involved. Hibernate builds its metamodel from the annotations alone, so this
 * stays a plain unit test - the whole point, since the suite runs without Docker.
 */
@DisplayName("answer_choice mapping")
class AnswerCollectionMappingTest {

    /**
     * The invariant: the collection table's foreign-key columns, in metamodel order, carry the
     * same names as the owner's primary-key columns in metamodel order. Equal lists mean
     * {@code submission_id} points at {@code submission_id}; a swap makes them differ.
     */
    @Test
    @DisplayName("binds submission_id and question_id to the matching answer columns")
    void keyColumnsLineUpWithTheOwnersPrimaryKey() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                // An explicit dialect plus no JDBC metadata access keeps boot entirely offline:
                // without these Hibernate would try to open a connection to infer the dialect.
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", "false")
                .applySetting("hibernate.temp.use_jdbc_metadata_defaults", "false")
                .build();
        try {
            Metadata metadata = new MetadataSources(registry)
                    .addAnnotatedClass(Answer.class)
                    .addAnnotatedClass(AnswerId.class)
                    .buildMetadata();

            PersistentClass answer = metadata.getEntityBinding(Answer.class.getName());
            assertThat(answer).as("Answer must be a mapped entity").isNotNull();

            List<String> ownerKey = answer.getIdentifier().getColumns().stream()
                    .map(Column::getName)
                    .toList();

            org.hibernate.mapping.Collection choices = metadata.getCollectionBindings().stream()
                    .filter(c -> "answer_choice".equals(c.getCollectionTable().getName()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no collection maps to answer_choice"));

            List<String> collectionKey = choices.getKey().getColumns().stream()
                    .map(Column::getName)
                    .toList();

            assertThat(ownerKey)
                    .as("answer's primary key should be the two id columns")
                    .containsExactlyInAnyOrder("submission_id", "question_id");

            assertThat(collectionKey)
                    .as("answer_choice's FK columns must line up with answer's PK, not be swapped")
                    .isEqualTo(ownerKey);
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
