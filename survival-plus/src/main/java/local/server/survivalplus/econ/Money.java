package local.server.survivalplus.econ;

/** Checks coin arithmetic before a balance is changed. */
final class Money {
    private Money() { }

    static boolean canAdd(long balance, long amount) {
        return balance >= 0 && amount >= 0 && amount <= Long.MAX_VALUE - balance;
    }
}
