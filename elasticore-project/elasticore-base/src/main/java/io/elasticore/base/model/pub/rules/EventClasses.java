package io.elasticore.base.model.pub.rules;

/**
 * A rule set that writes a class for each event an entity declares with {@code @event}.
 *
 * The runner names the classes that two values of the model make one name of - the event LinePlaced of Sale and the
 * event Placed of SaleLine, both SaleLinePlacedEvent - and to tell two of one name apart it asks what each carries:
 * the types its constructor takes. It asks every configured set without learning which one answered.
 */
public interface EventClasses {

    /** What the class of that event carries: the types its constructor takes; null where the set writes none of it. */
    String carried(EntitySpec spec, String event);
}
