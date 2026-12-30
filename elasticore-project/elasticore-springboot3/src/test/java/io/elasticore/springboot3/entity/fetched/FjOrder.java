package io.elasticore.springboot3.entity.fetched;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import java.util.ArrayList;
import java.util.List;

/** An order with a list of items and the shop it was placed in, for a fetch join to read. */
@Entity
public class FjOrder {
    @Id
    public Long id;

    public String title;

    @OneToMany(mappedBy = "order")
    public List<FjItem> items = new ArrayList<>();

    @ManyToOne
    public FjShop shop;
}
