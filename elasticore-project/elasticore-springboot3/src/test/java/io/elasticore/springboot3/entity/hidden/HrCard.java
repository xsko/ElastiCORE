package io.elasticore.springboot3.entity.hidden;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import org.hibernate.annotations.SQLRestriction;

/** A row its filter may hide, which may itself name a hidden one. */
@Entity
@SQLRestriction("gone = 0")
public class HrCard {
    @Id
    private Long id;

    private String name;

    private int gone;

    @ManyToOne(fetch = FetchType.LAZY)
    private HrCard replaces;

    protected HrCard() {}

    public HrCard(Long id, String name, int gone, HrCard replaces) {
        this.id = id;
        this.name = name;
        this.gone = gone;
        this.replaces = replaces;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public HrCard getReplaces() {
        return replaces;
    }
}
