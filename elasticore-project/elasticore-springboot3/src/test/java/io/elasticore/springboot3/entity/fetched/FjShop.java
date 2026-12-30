package io.elasticore.springboot3.entity.fetched;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/** The shop an order was placed in. */
@Entity
public class FjShop {
    @Id
    public Long id;

    public String name;
}
