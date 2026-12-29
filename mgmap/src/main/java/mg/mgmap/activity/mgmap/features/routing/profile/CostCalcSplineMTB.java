package mg.mgmap.activity.mgmap.features.routing.profile;

import java.lang.invoke.MethodHandles;
import java.util.Locale;
import java.util.WeakHashMap;

import mg.mgmap.activity.mgmap.features.routing.CostCalculator;
import mg.mgmap.activity.mgmap.features.routing.profile.splinefunc.IfSpline;
import mg.mgmap.generic.graph.WayAttributs;
import mg.mgmap.generic.util.basic.MGLog;

public class CostCalcSplineMTB implements CostCalculator {
    enum dir {up,down,none,oneway}
    private static final float distFactMTBTracks = 0.9f;
    private static final MGLog mgLog = new MGLog(MethodHandles.lookup().lookupClass().getName());
    private static final WeakHashMap<CostCalcSplineMTB,WayAttributs> AttributsHashMap = new WeakHashMap<>();
    private final float mfd;
    private final dir direction;
    private final IfSpline surfaceCatSpline;
    private final short surfaceCat;
    private final CostCalcSplineProfile mProfileCalculator;

    public CostCalcSplineMTB(WayAttributs wayTagEval, CostCalcSplineProfile profile) {
        mProfileCalculator = profile;
        if ( mgLog.level.ordinal() <= MGLog.Level.VERBOSE.ordinal() ){
            AttributsHashMap.put(this,wayTagEval);
        }
        dir direction = null;
        int mtbUp = -1;
        int mtbDn = -1;
        float  distFactor;
        int surfaceLevel = TagEval.getSurfaceCat(wayTagEval);
        if (TagEval.getNoAccess(wayTagEval)){
            distFactor = 10;
            surfaceLevel = (surfaceLevel>0) ? surfaceLevel :2;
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
                    case "mtbs_4" -> 4;
                    case "mtbs_5" -> 5;
                    default -> 6;
                };
            }
            if ("path".equals(wayTagEval.highway)) {
                if (surfaceLevel<=0 || surfaceLevel >= 3 || mtbUp >= 0 || mtbDn >= 0) {
                    surfaceLevel = 6;
                    distFactor = 1f;
                } else if ("bic_yes".equals(wayTagEval.bicycle) || "bic_designated".equals(wayTagEval.bicycle) || "bic_permissive".equals(wayTagEval.bicycle) || TagEval.isBikeRoute(wayTagEval) || wayTagEval.mtbScaleUp != null || wayTagEval.mtbScale != null){
                    distFactor = 1.0f;
                } else if ("bic_no".equals(wayTagEval.bicycle) || "bic_destination".equals(wayTagEval.bicycle)){
                    distFactor = 2.0f;
                } else {
                    //noinspection NonStrictComparisonCanBeEquality
                    surfaceLevel = surfaceLevel <= 1 ? 2 : surfaceLevel;
                    distFactor = 1.35f;
                }
            } else if ("track".equals(wayTagEval.highway) || "unclassified".equals(wayTagEval.highway)) {
                surfaceLevel = (surfaceLevel > 0) ? surfaceLevel : 4;
                if ( surfaceLevel >= 3 && mtbDn >= 0 ) {
                    distFactor = distFactMTBTracks;
                } else {
                    distFactor = 1.0f;
                }

            } else if ("steps".equals(wayTagEval.highway)) {
                surfaceLevel = 6; // treat steps as mtb scale 3.
                mtbDn = 3;
                mtbUp = 3;
                distFactor = 10f;
                if ("up".equals(wayTagEval.incline_dir))
                    direction = dir.up;
                else if ("down".equals(wayTagEval.incline_dir))
                    direction = dir.down;
                else
                    direction = dir.none;
            } else {
                TagEval.Factors factors = TagEval.getFactors(wayTagEval, (short) surfaceLevel, true);
                surfaceLevel = factors.surfaceCat;
                if (surfaceLevel==0)
                    distFactor = (float) (factors.distFactor / TagEval.minDistfSc0);
                else
                    distFactor = (float) factors.distFactor;
            }
        }
        try {
            this.surfaceCat = (short) ((IfMTBContextDetails) mProfileCalculator.getContext()).getSc2MTBc().getSurfaceCat(surfaceLevel,mtbDn,mtbUp);
            this.surfaceCatSpline = mProfileCalculator.getCostFunc(surfaceCat);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        if (wayTagEval.onewayBic)
            this.direction = dir.oneway;
        else
            this.direction = direction;
        mfd =  distFactor;
    }


    public double calcCosts(double dist, float vertDist, boolean primaryDirection){
        if (dist<0.0000001) return 0.000001;
        float costf = surfaceCatSpline.valueAt(vertDist / (float) dist);
        double cost;
        if (direction!=null)
            if ( direction == dir.oneway && !primaryDirection)
                cost = mfd*dist*costf + dist * 5 ;
            else if ((direction==dir.up&&primaryDirection) || (direction==dir.down&&!primaryDirection))
                // stairs uphill
                cost = dist * Math.max( mfd*surfaceCatSpline.valueAt(0.1f) , costf ) ;
            else if (direction==dir.none)
                // stairs without up/down attribute
                cost = mfd/2d*dist*costf ;
            else if (direction!=dir.oneway) {
                // stairs downhill
                cost = (1d + mfd / 2d * (0.2f+0.8f*ProfileUtil.sig((((IfMTBContextDetails) mProfileCalculator.getContext()).getSDn() / 100d - 1d)))) * dist * costf ;
            }
            else
                cost = mfd*dist*costf ;
        else
            cost = mfd*dist*costf ;
        return cost;
    }

    @Override
    public double heuristic(double dist, float vertDist) {
        return mProfileCalculator.heuristic(dist, vertDist);
    }


    @Override
    public long getDuration(double dist, float vertDist) {
        if (dist >= 0.00001) {
            float slope = vertDist / (float) dist;
            float spm ; //mfd*surfaceCatSpline.valueAt(slope); //
            try {
                spm = mProfileCalculator.getDurationSpline(surfaceCat).valueAt(slope);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            mgLog.v(()-> {
                float costf = mfd*surfaceCatSpline.valueAt(slope)/mProfileCalculator.getRefCosts();
                float v = 3.6f/spm;
                WayAttributs wayAttributs = AttributsHashMap.get(this);
                String wayAttrString = (wayAttributs!=null) ? wayAttributs.toDetailedString() : "";
                return String.format(Locale.ENGLISH, "%s Slope=%6.2f v=%5.2f time=%6.2f dist=%5.2f cost=%6.2f mfd=%3.2f costf=%5.2f %s",
                     mProfileCalculator.getContext().getSurfaceCatTxt(surfaceCat),100f*slope,v, spm *dist,dist, calcCosts(dist,vertDist,true),mfd,costf, wayAttrString);
            });
            return (long) (1000*dist*spm);
        } else return 0;
    }

    public static float getMinDistFactSC(int surfaceCat) {
        return (surfaceCat >= 3 && surfaceCat <=5)? distFactMTBTracks:1f;
    }
}
