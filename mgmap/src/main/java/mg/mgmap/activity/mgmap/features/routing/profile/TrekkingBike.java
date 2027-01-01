package mg.mgmap.activity.mgmap.features.routing.profile;

import mg.mgmap.R;
import mg.mgmap.activity.mgmap.features.routing.CostCalculator;
import mg.mgmap.activity.mgmap.features.routing.RoutingProfile;
import mg.mgmap.generic.graph.WayAttributs;

public class TrekkingBike extends RoutingProfile {
    public TrekkingBike( int powerPercent ) {
        setPowerPercent(powerPercent);
    }

    public TrekkingBike( ) {
        this(100);
    }

    @Override
    public void setPowerPercent(int powerPercent) {
        setCostCalculator(new CostCalcSplineProfile( new SplineProfileContextTrekkingBike(powerPercent)));
    }

    protected CostCalculator getCostCalculator(CostCalculator profileCalculator, WayAttributs wayAttributs) {
        return new CostCalcSplineTrekkingBike(wayAttributs, (CostCalcSplineProfile) profileCalculator);
    }


    @Override
    public int getIconIdActive() {
        return R.drawable.rp_trekking_a;
    }
    @Override
    protected int getIconIdInactive() {
        return R.drawable.rp_trekking_i;
    }
    protected int getIconIdCalculating() {
        return R.drawable.rp_trekking_c;
    }

}
