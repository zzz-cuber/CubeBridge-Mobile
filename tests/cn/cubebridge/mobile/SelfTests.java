package cn.cubebridge.mobile;
public final class SelfTests {
    public static void main(String[] args) {
        String result=SelfCheck.run();
        System.out.println(result);
        if(!result.startsWith("6 ")) throw new AssertionError(result);
    }
}
