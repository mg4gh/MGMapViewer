package mg.mgmap.activity.mgmap.features.routing.profile;

import static java.lang.Math.abs;

import java.lang.invoke.MethodHandles;
import java.util.Locale;

import mg.mgmap.activity.mgmap.features.routing.CostCalculator;
import mg.mgmap.generic.graph.WayAttributs;
import mg.mgmap.generic.util.basic.MGLog;

public class CostCalculatorMTB implements CostCalculator {
    private static final MGLog mgLog = new MGLog(MethodHandles.lookup().lookupClass().getName());
    private static final double ful = 1 - 0.833; // reduction of uphill slope limit with delta mtbscaleUp
    private static final double fdl = 1 - 0.833; // reduction of downhill slope limit with delta mtbscale
    private final double mUpSlopeLimit; //  up to this slope base Costs
    private final double mDnSlopeLimit;
    private final double mDelta;
    private final double mfud;
    private final double mfdd;
    private final short surfaceCat;
    private final CostCalculatorTwoPieceFunc mProfileCalculator;
    private final boolean oneway;

    public CostCalculatorMTB(WayAttributs wayTagEval, CostCalculatorTwoPieceFunc profile) {
        mProfileCalculator = profile;
        oneway = wayTagEval.onewayBic;
        double mtbUp = -2;
        double mtbDn = -2;
        double mfud = 1;
        double mfdd = 1;
        double deltaUp = 0;
        double deltaDn = 0;
        short surfaceCat = TagEval.getSurfaceCat(wayTagEval);
//        surfaceCat = ( surfaceCat == 0) ? 4: surfaceCat;
        if (TagEval.getNoAccess(wayTagEval)) {
            mfud = 10;
            mfdd = 10;
            surfaceCat = 4;
        } else {
            if (wayTagEval.mtbScaleUp != null) {
                mtbUp = switch (wayTagEval.mtbScaleUp) {
                    case "mtbu_0" -> 0;
                    case "mtbu_1" -> 1;
                    case "mtbu_2" -> 2;
                    case "mtbu_3" -> 3;
                    case "mtbu_4" -> 4;
                    default -> 5;
                };
            }
            if (wayTagEval.mtbScale != null) {
                mtbDn = switch (wayTagEval.mtbScale) {
                    case "mtbs_0" -> 0;
                    case "mtbs_1" -> 1;
                    case "mtbs_2" -> 2;
                    case "mtbs_3" -> 3;
                    default -> 4;
                };
            }
            if (mtbUp <= 0) mtbUp = mtbDn + 1;
            if (mtbUp - mProfileCalculator.mKlevel >= 1 )
                deltaUp = Math.sqrt( mtbUp - mProfileCalculator.mKlevel);
            if (mtbDn - mProfileCalculator.mSlevel >= 1 )
                deltaDn = Math.sqrt( mtbDn - mProfileCalculator.mSlevel);
            if ("path".equals(wayTagEval.highway)) {
                if (mtbUp < 0) deltaUp = 1;
                if (mtbDn < 0) deltaDn = 1;
                surfaceCat = (surfaceCat>0) ? surfaceCat :4;
            } else if ("track".equals(wayTagEval.highway) || "unclassified".equals(wayTagEval.highway)) {
                surfaceCat = (surfaceCat>0) ? surfaceCat :4;
                mfud = 1.25;
                mfdd = 1.25;
                if (surfaceCat == 3 ) {
                    if (mtbUp < 0) deltaUp = 0.5;
                    if (mtbDn < 0) deltaDn = 0.5;
                } else if (surfaceCat >= 4){
                    if (mtbUp < 0) deltaUp = 1;
                    if (mtbDn < 0) deltaDn = 1;
                }
            } else if ("steps".equals(wayTagEval.highway)) {
                mfud = 15;
                deltaUp = 2;
                if ( mProfileCalculator.mSlevel == 3 ) {
                    mfdd = 2.5;
                    surfaceCat = 3;
                } else if (mProfileCalculator.mSlevel == 2) {
                    mfdd = 5;
                    surfaceCat = 5;
                } else {
                    mfdd = 15;
                    surfaceCat = 10;
                }
                deltaDn = 2;
            } else {
                TagEval.Factors factors = TagEval.getFactors(wayTagEval, surfaceCat,true);
                surfaceCat = factors.surfaceCat;
                double distFactor = (surfaceCat == 0) ? factors.distFactor*1.3 : factors.distFactor ;
                mfud = distFactor;
                mfdd = distFactor;
            }
        }
        this.surfaceCat = surfaceCat;
        this.mfud = mfud;
        this.mfdd = mfdd;
        mUpSlopeLimit = profile.mUpSlopeLimit * (1-ful*deltaUp);
        mDelta =  (1-fdl*deltaDn);
        mDnSlopeLimit = profile.mDnSlopeLimit * mDelta;
    }


    public double calcCosts(double dist, float vertDist, boolean primaryDirection){
        if (dist <= 0.0000001 ) {
            return 0.0001;
        }
        double slope = vertDist / dist;
        if ( abs(slope) >=  10.0 ) mgLog.e("Suspicious Slope in calcCosts. Dist:" + dist + " VertDist:" + vertDist + " Slope:" + slope);
        double cost;
        double relslope;
        if (slope >= 0) {
            relslope = slope / mUpSlopeLimit;
            if (relslope <= 1)
                cost = dist* ( mfud + relslope * CostCalculatorTwoPieceFunc.fu);
            else
                cost = dist* ( mfud + relslope * ( CostCalculatorTwoPieceFunc.fu + (relslope - 1) * CostCalculatorTwoPieceFunc.fus));
        } else {
            relslope = slope / mDnSlopeLimit;
            if (relslope <= 1)
                cost = dist* ( mfdd + relslope * mDelta * CostCalculatorTwoPieceFunc.fd);
            else
                cost = dist* ( mfdd + relslope * mDelta *( CostCalculatorTwoPieceFunc.fd + (relslope - 1) * CostCalculatorTwoPieceFunc.fds));
        }
        if ( oneway && !primaryDirection)
            cost = cost + dist * 5;
//        mgLog.d("cost="+cost + " dist="+dist+" vertDist="+vertDist);
        return cost + 0.0001;
    }


    @Override
    public double heuristic(double dist, float vertDist) {
        return mProfileCalculator.heuristic(dist, vertDist);
    }

    @Override
    public long getDuration(double dist, float vertDist) {
        if (dist >= 0.00001) {
           float slope = (float) (vertDist / dist);
           double spm = DurationSplineFunctionFactory.getInst().getDurationSplineFunction(mProfileCalculator.mKlevel,mProfileCalculator.mSlevel,surfaceCat,mProfileCalculator.mBicType).valueAt(slope);
           double time = dist*spm;
           double v = 3.6/spm;
           double costs = calcCosts(dist,vertDist,true);
           mgLog.v(()-> String.format(Locale.ENGLISH, "Slope=%.2f v=%.2f time=%.2f dist=%.2f cost=%.2f surfaceCat=%s costf=%.2f",100f*slope, v,time,dist,costs, surfaceCat,costs/dist));
           return (long) ( 1000 * time );
       } else return 0;
        // return ( dist >= 0.00001) ? (long) ( 1000 * dist * DurationSplineFunctionFactory.getInst().getDurationSplineFunction(mProfileCalculator.mKlevel,mProfileCalculator.mSlevel,surfaceCat,mProfileCalculator.mBicType).valueAt((float) (vertDist/dist))) : 0;
    }


}
