package tn.examflow.exam.exam;

/**
 * The three kinds of question (decision 7).
 *
 * <p>Grading is all-or-nothing per question in every case; see
 * {@code tn.examflow.exam.grading.GradingEngine}.
 */
public enum QuestionType {

    /** One correct choice. Picking it scores the question's points. */
    QCM_SINGLE,

    /** Several correct choices. Full points only for exactly the correct set. */
    QCM_MULTI,

    /** Free text, compared to the accepted answers after normalisation. */
    SHORT;

    /** True for the two multiple-choice kinds, which need choices rather than accepted answers. */
    public boolean isMultipleChoice() {
        return this == QCM_SINGLE || this == QCM_MULTI;
    }
}
