// Signatures only, so LWJGL can be compiled with "--release 8", which hides sun.misc.
// Not part of the jar: the real class in the Java runtime is used when running.
package sun.misc;

public final class Unsafe {
    // Not compile-time constants, so that the values are read from the real class when running.
    public static final int ARRAY_CHAR_BASE_OFFSET = Integer.parseInt("0");
    public static final int ARRAY_BYTE_BASE_OFFSET = Integer.parseInt("0");
    public static final int ARRAY_SHORT_BASE_OFFSET = Integer.parseInt("0");
    public static final int ARRAY_INT_BASE_OFFSET = Integer.parseInt("0");
    public static final int ARRAY_LONG_BASE_OFFSET = Integer.parseInt("0");
    public static final int ARRAY_FLOAT_BASE_OFFSET = Integer.parseInt("0");
    public static final int ARRAY_DOUBLE_BASE_OFFSET = Integer.parseInt("0");
    public native boolean getBoolean(long address);
    public native boolean getBoolean(Object target, long offset);
    public native void putBoolean(long address, boolean value);
    public native void putBoolean(Object target, long offset, boolean value);
    public native char getChar(long address);
    public native char getChar(Object target, long offset);
    public native void putChar(long address, char value);
    public native void putChar(Object target, long offset, char value);
    public native byte getByte(long address);
    public native byte getByte(Object target, long offset);
    public native void putByte(long address, byte value);
    public native void putByte(Object target, long offset, byte value);
    public native short getShort(long address);
    public native short getShort(Object target, long offset);
    public native void putShort(long address, short value);
    public native void putShort(Object target, long offset, short value);
    public native int getInt(long address);
    public native int getInt(Object target, long offset);
    public native void putInt(long address, int value);
    public native void putInt(Object target, long offset, int value);
    public native long getLong(long address);
    public native long getLong(Object target, long offset);
    public native void putLong(long address, long value);
    public native void putLong(Object target, long offset, long value);
    public native float getFloat(long address);
    public native float getFloat(Object target, long offset);
    public native void putFloat(long address, float value);
    public native void putFloat(Object target, long offset, float value);
    public native double getDouble(long address);
    public native double getDouble(Object target, long offset);
    public native void putDouble(long address, double value);
    public native void putDouble(Object target, long offset, double value);
    public native Object getObject(Object target, long offset);
    public native void putObject(Object target, long offset, Object value);
    public native Object allocateInstance(Class<?> type) throws InstantiationException;
    public native long objectFieldOffset(java.lang.reflect.Field field);
    public native int pageSize();
    public native void setMemory(long address, long bytes, byte value);
    public native void copyMemory(long source, long target, long bytes);
    public native void copyMemory(Object source, long sourceOffset, Object target, long targetOffset, long bytes);
}
