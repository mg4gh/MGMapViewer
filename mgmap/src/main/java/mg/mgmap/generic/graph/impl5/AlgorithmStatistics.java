package mg.mgmap.generic.graph.impl5;

import androidx.annotation.NonNull;

import java.util.Locale;

public class AlgorithmStatistics {

    long duration = 0;
    int cntTotal = 0;
    int cntRelaxed = 0;
    int cntSettled = 0;
    int resultPathLength = 0;
    double matchCost = 0;
    int removedNodeRefs = 0;
    int dNodeRefCnt = 0;
    int prioQueueSize = 0;
    int maxPrioQueueSize = 0;


    long fixNanos = 0; // summerize time in fixGraph of DGraphTile
    long smoothNanos = 0; // summerize time in smooth of DGraphTile
    long setupNanos = 0; // // summerize time from start of setupStarted till end of setupFinished of DGraphTile (includes fix and smooth)
    long loadNanos = 0; // summerize time for calls to wayProvider.getWays() in DGraphTileFactory
    long addNanos = 0; // summerize time for calls to wayProvider.getWays() in DGraphTileFactory

    @NonNull
    @Override
    public String toString() {
        return String.format(Locale.ENGLISH, """
                        
                        duration=%dms fixMs=%.1fms smooth=%.1fms setupMs=%.1fms loadMs=%.1fms addMs=%.1fms
                        cntTotal=%d cntRelaxed=%d cntSettled=%d resultPathLength=%d matchCost=%.6f
                        removedNodeRefs=%d, dNodeRefCnt=%d prioQueueSize=%d maxPrioQueueSize=%d""",
                duration, fixNanos/1000000.0, smoothNanos/1000000.0, setupNanos/1000000.0, loadNanos/1000000.0, addNanos/1000000.0,
                cntTotal, cntRelaxed, cntSettled, resultPathLength, matchCost,
                removedNodeRefs, dNodeRefCnt,prioQueueSize,maxPrioQueueSize);
    }
}
