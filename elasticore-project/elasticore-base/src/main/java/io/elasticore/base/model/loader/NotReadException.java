package io.elasticore.base.model.loader;

import java.io.File;

/**
 * An env.yml a domain cannot be loaded with, or a model nothing can be made of. Its message is for the person who
 * wrote the file - the place, what is there, what to write - so a generator prints it alone, without a stack trace.
 */
public final class NotReadException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    /** At the last of these keys the file has (DslLocations.place). */
    NotReadException(File file, String why, String... keys) {
        super(DslLocations.place(file, keys) + ": " + why);
    }

    /** What is wrong with the model, after the line it points at (DslLocations.located). */
    public NotReadException(String why) {
        super(DslLocations.located(why));
    }

    /** At what stopped the parser. */
    NotReadException(File file, YamlProblem problem, Throwable cause) {
        super(DslLocations.place(file, problem.line()) + ": " + problem.text(null), cause);
    }
}
