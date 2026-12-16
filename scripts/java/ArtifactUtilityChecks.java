package dev.govnoshevanie2;

/** Small launch-time helper for the native artifact utility arithmetic. */
public final class ArtifactUtilityChecks {
    public static void main(String[] args) {
        require(ArtifactUtility.chestRolls(4,2.3,0.4f)==6,"whole chest rolls");
        require(ArtifactUtility.chestRolls(4,2.3,0.2f)==7,"fractional chest roll success");
        require(ArtifactUtility.chestRolls(4,0.3,0.4f)==4,"fractional chest roll failure");
        require(ArtifactUtility.chestRolls(4,0.3,0.2f)==5,"fractional chest roll success only");
        require(ArtifactUtility.chestRolls(Integer.MAX_VALUE-1,4,0)==Integer.MAX_VALUE,"chest roll overflow safety");
        require(ArtifactUtility.chestRolls(4,Double.NaN,0)==4,"nonfinite bonus ignored");
    }

    private static void require(boolean condition,String check) {
        if(!condition)throw new AssertionError(check);
    }
}
