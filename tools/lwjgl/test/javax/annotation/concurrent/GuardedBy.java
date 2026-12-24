// Stand-in for a JSR-305 annotation; compile time only.
package javax.annotation.concurrent;

public @interface GuardedBy {
    String value();
}
