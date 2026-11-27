public final class BalanceGuardTest {
    public static void main(String[] args) {
        require(BalanceGuard.shouldRecharge(3.50, 5.00) == BalanceGuard.Decision.RECHARGE_REQUIRED, "low balance must recharge");
        require(BalanceGuard.shouldRecharge(5.00, 5.00) == BalanceGuard.Decision.NO_ACTION, "threshold balance must wait");
        System.out.println("BalanceGuardTest passed");
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
