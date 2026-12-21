package mg.mgmap.activity.mgmap.features.routing.profile;

import mg.mgmap.activity.mgmap.features.routing.profile.splinefunc.CubicSpline;
import mg.mgmap.activity.mgmap.features.routing.profile.splinefunc.IfSpline;
import mg.mgmap.activity.mgmap.features.routing.profile.splinefunc.IfSplineDef;
import mg.mgmap.activity.mgmap.features.routing.profile.splinefunc.LinearSpline;
import mg.mgmap.activity.mgmap.features.routing.profile.splinefunc.SplineUtil;

public class SplineProfileContextHiking implements IfSplineProfileContext {
    private static final float[] cTerr = {0.005f,0.006f,0.008f,0.01f,0.012f,0.015f,0.015f};
    private static final float watt0 = 65.0f ;
    private static final float t_ref = (float) (1f/ProfileUtil.getWalkingVelocity(0,watt0,cTerr[0]));

    private final int powerDurPercent ;
    boolean fullCalc;



    public SplineProfileContextHiking(boolean fullCalc,int powerDurPercent){
        this.fullCalc = fullCalc;
        if (powerDurPercent>0)
            this.powerDurPercent = Math.max(50, Math.min(powerDurPercent, 200));
        else
            this.powerDurPercent = 100;

    }

    @Override
    public int getMaxSurfaceCat() {
        return 6;
    }

    @Override
    public int getScHeuristicRefSpline() {
        return 0;
    }

    @Override
    public int getScProfileSpline() {
        return 3;
    }

    @Override
    public IfSpline calcCostSpline(int sc) {
//        float[] slopes = {-0.4f,-.3f,0f,0.3f,0.4f};
//        float[] durations = {3f,1f,1f,4f,6f};
//        float[] durations = {3f,1f,1f,2f,4f};
//        return new LinearSpline(slopes, durations, new IfSplineDef.Linear());
        return calcSpline(sc, watt0);
    }

    @Override
    public IfSpline calcDurationSpline(int sc) {
       return calcSpline(sc, watt0*powerDurPercent/100f);
    }

    public IfSpline calcSpline(int sc, float watt0) {

        float t_base = (float) (1f/ProfileUtil.getWalkingVelocity(0,watt0,cTerr[sc]));

        float fd = 7f*t_base/t_ref;
        float t_m75Pcnt = t_base/1.2f;

        float[] slopes = new float[]{-0.5f, -0.3f, -0.075f, 0.0f, 0.2f, 0.5f};
        float[] durations = new float[slopes.length];

        durations[2] = t_m75Pcnt;
        durations[1] = durations[2] + (-slopes[1]+slopes[2])*fd;
        durations[0] = durations[1] + (-slopes[0]+slopes[1])*fd*1.6f;

        durations[3] = t_base;
        durations[4] = (float) (1f/ProfileUtil.getWalkingVelocity(slopes[4],watt0*1.5f,cTerr[sc]));
        durations[5] = (float) (1.1f/ProfileUtil.getWalkingVelocity(slopes[5],watt0*1.5f,cTerr[sc]));

        return new CubicSpline(slopes, durations, new IfSplineDef.Natural());
    }

    @Override
    public float getMinDistFactSC(int surfaceCategory) {
        return 1f;
    }

    @Override
    public String getSurfaceCatTxt(int sc) {
        return String.format("Hiking sl=%1d", sc+1);
    }
}
