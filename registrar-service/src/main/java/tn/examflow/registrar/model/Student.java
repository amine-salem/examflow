package tn.examflow.registrar.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A student known by the registrar (table "student"). */
@Entity
@Table(name = "student")
public class Student {

    @Id
    private String id;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    /** false = fees unpaid, so the student is not eligible (FEES_UNPAID). */
    @Column(name = "fees_paid", nullable = false)
    private boolean feesPaid;

    /** Required by JPA. */
    protected Student() {
    }

    public String getId() {
        return id;
    }

    public String getFullName() {
        return fullName;
    }

    public boolean isFeesPaid() {
        return feesPaid;
    }
}