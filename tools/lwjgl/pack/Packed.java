/** Packed with pack200 and unpacked again by test.sh. The lambda uses newer class file features. */
public class Packed {
    public static void main(String[] args) {
        Runnable report = () -> System.out.println("unpack200 test passed");
        report.run();
    }
}
