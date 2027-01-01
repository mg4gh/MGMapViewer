package mg.mgmap.activity.mgmap.features.routing.profile;

import mg.mgmap.R;
import mg.mgmap.activity.mgmap.features.routing.CostCalculator;
import mg.mgmap.activity.mgmap.features.routing.RoutingProfile;
import mg.mgmap.generic.graph.WayAttributs;

public class Hiking extends RoutingProfile {

    public Hiking(int powerPercent) {
        setPowerPercent(powerPercent);
    }

    public Hiking( ) {
        this(100);
    }

    @Override
    public void setPowerPercent(int powerPercent) {
        setCostCalculator(new CostCalcSplineProfile(new SplineProfileContextHiking(true,powerPercent)));
    }

    protected CostCalculator getCostCalculator(CostCalculator profileCalculator, WayAttributs wayAttributs) {
        return new CostCalcSplineHiking(wayAttributs,(CostCalcSplineProfile) profileCalculator);
    }
    @Override
    public int getIconIdActive() {
        return R.drawable.rp_hiking_a;
    }

    @Override
    protected int getIconIdInactive() {
        return R.drawable.rp_hiking_i;
    }

    @Override
    protected int getIconIdCalculating() {
        return R.drawable.rp_hiking_c;
    }
}
