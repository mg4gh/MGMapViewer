package mg.mgmap.activity.mgmap.features.routing.profile;

import mg.mgmap.R;
import mg.mgmap.activity.mgmap.features.routing.CostCalculator;
import mg.mgmap.activity.mgmap.features.routing.RoutingProfile;
import mg.mgmap.generic.graph.WayAttributs;

public class MTB_K1S1 extends RoutingProfile {

    public MTB_K1S1(int powerPercent ) {
        setPowerPercent(powerPercent);
    }

    public MTB_K1S1( ) {
        this(100);
    }

    @Override
    public void setPowerPercent(int powerPercent) {
        setCostCalculator(new CostCalcSplineProfile( new SplineProfileContextMTB(100,100,powerPercent) ));
    }

    protected CostCalculator getCostCalculator(CostCalculator profileCalculator, WayAttributs wayAttributs) {
        return new CostCalcSplineMTB(wayAttributs, (CostCalcSplineProfile) profileCalculator);
    }


    @Override
    public int getIconIdActive() {
        return R.drawable.rp_mtb_k1s1_a;
    }

    @Override
    protected int getIconIdInactive() {
        return R.drawable.rp_mtb_k1s1_i;
    }
    @Override
    protected int getIconIdCalculating() {
        return R.drawable.rp_mtb_k1s1_c;
    }
}
