// Compile-time stand-in for the JSpecify annotation LWJGL 3.4 uses; not shipped.
package org.jspecify.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

@Target({ElementType.TYPE_USE})
public @interface Nullable {
}
