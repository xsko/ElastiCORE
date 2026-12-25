package io.elasticore.springboot3.entity.given;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** A row whose key the database gives when it is saved. */
@Entity
public class GvBuyer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long buyerId;
}
