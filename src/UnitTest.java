public class UnitTest {
    private static UnitTestResult totaltests = new UnitTestResult("totalTests");

    public static void main(String[] args) {
        // The tests use assert, which Java ignores unless it is started with -ea
        if (!UnitTest.class.desiredAssertionStatus()) {
            System.err.println("Assertions are disabled. Run the tests with: java -ea -cp <classes> UnitTest");
            System.exit(2);
        }
        System.out.println("Running all unit tests");
        doTests();
        System.out.println(totaltests.getTestsFinished() + " of " + totaltests.getTestsRun() + " passed.");
        if(totaltests.getTestsFinished() == totaltests.getTestsRun()) {
            System.out.println("SUCCESS");
        }
        else {
            System.out.println("FAIL");
            System.out.println(totaltests.getErrors());
            System.exit(1);
        }
    }

    private static void doTests() {
        totaltests.factorResults(Queue.UnitTest());
        totaltests.factorResults(LoopingQueue.UnitTest());
        totaltests.factorResults(BatchServerQueue.UnitTest());
        totaltests.factorResults(Station.UnitTest());
        totaltests.factorResults(Config.UnitTest());
        totaltests.factorResults(CommuteDemand.UnitTest());
        totaltests.factorResults(Simulation.UnitTest());
    }
}
