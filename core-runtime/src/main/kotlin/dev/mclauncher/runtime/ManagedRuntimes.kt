package dev.mclauncher.runtime

/*
 * The Java runtimes the launcher downloads by itself: OpenJDK built for Android arm64 by the
 * FoldCraftLauncher team (https://github.com/FCL-Team/Android-OpenJDK-Build), as committed in their
 * launcher's repository. OpenJDK is under GPL-2.0 with the Classpath Exception. The commit and the
 * checksums are fixed here, so the files cannot change unnoticed.
 */
private const val BASE = "https://raw.githubusercontent.com/FCL-Team/FoldCraftLauncher/" +
    "659c3ab91a5fbad914cc0d1d6cf93f9ac8103bbd/FCL/src/main/jreAssets/app_runtime/java"

data class ManagedPart(val url: String, val sha256: String, val bytes: Long)

/** A runtime comes as two archives: the Java classes, and the arm64 programs. */
data class ManagedRuntime(val major: Int, val parts: List<ManagedPart>) {
    val name get() = "java-$major"
}

val managedRuntimes = listOf(
    ManagedRuntime(8, listOf(
        ManagedPart("$BASE/jre8/universal.tar.xz",
            "514d75a012914d25d153579216d9210f32f91089a30d1fd1af23d33c62e1fe01", 9561448),
        ManagedPart("$BASE/jre8/bin-arm64.tar.xz",
            "49af1a4193d03d0b190e5e1992768046df1d02d5df258224ef02564d901010df", 4385620),
    )),
    ManagedRuntime(17, listOf(
        ManagedPart("$BASE/jre17/universal.tar.xz",
            "8c82167918ee78e84ea9903245fc7bf3dbd340404b9e0c0fad9a2644666912a5", 17155612),
        ManagedPart("$BASE/jre17/bin-arm64.tar.xz",
            "4e987ad08352e170ec047a19cb32dba959c3de681687ec44d08d5a8f074326dd", 4580344),
    )),
    ManagedRuntime(21, listOf(
        ManagedPart("$BASE/jre21/universal.tar.xz",
            "7ceefa93f4db3bd3b7019e60cd8bffa8e0a91eef1dedd317d8032682bdbbc1dd", 19122240),
        ManagedPart("$BASE/jre21/bin-arm64.tar.xz",
            "e303d71affaa3d6fa215588f75928534c5358a2cf3f201143991d06b95cd4d5b", 4804640),
    )),
    ManagedRuntime(25, listOf(
        ManagedPart("$BASE/jre25/universal.tar.xz",
            "812ba03f24873b4ca566f6dfda611e3133088188f96efc9d4b49d7f63ede5b0a", 32916952),
        ManagedPart("$BASE/jre25/bin-arm64.tar.xz",
            "b2b4355226ce51c9e2328c5e5329bf45765410a1fd8f97fb3ba7b716680cabda", 5461920),
    )),
)

/** The runtime to download for a version that asks for Java [required], if there is one. */
fun managedFor(required: Int): ManagedRuntime? = when {
    required <= 8 -> managedRuntimes.first { it.major == 8 }
    else -> managedRuntimes.firstOrNull { it.major >= required }
}
