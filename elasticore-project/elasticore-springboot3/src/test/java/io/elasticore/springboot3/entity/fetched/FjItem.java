package io.elasticore.springboot3.entity.fetched;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

/** An item of an order. */
@Entity
public class FjItem {
    @Id
    public Long id;

    public String name;

    @ManyToOne
    public FjOrder order;
}
