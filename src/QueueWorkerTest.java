public class QueueWorkerTest {
    public static void main(String[] args) {
        GameJob asset = new GameJob("asset-test-001", JobKind.PLAYER_ASSET, 1000L);
        require(RateDecision.decide(asset, 1500L, 1000L) == RateDecisionResult.WAIT,
                "an asset inside the interval waits");
        require(RateDecision.decide(asset, 2000L, 1000L) == RateDecisionResult.PROCESS,
                "an asset at the interval is processed");
        System.out.println("QueueWorkerTest passed");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
