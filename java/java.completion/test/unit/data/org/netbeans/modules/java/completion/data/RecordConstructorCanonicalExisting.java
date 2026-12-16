package test;

public class Test {

    public record Example(int a, String b) {
        public Example(int a, String b) {
            this.a = a;
            this.b = b;
        }

    }
}
