package io.elasticore.springboot3.entity.pointing;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/** A row others point to. */
@Entity
public class PrPost {
    @Id
    private Long id;

    protected PrPost() {}

    public PrPost(Long id) {
        this.id = id;
    }
}
