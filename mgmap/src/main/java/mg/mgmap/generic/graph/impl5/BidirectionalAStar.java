/*
 * Copyright 2017 - 2021 mg4gh
 *
 * This program is free software: you can redistribute it and/or modify it under the
 * terms of the GNU Lesser General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 * PARTICULAR PURPOSE. See the GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License along with
 * this program. If not, see <http://www.gnu.org/licenses/>.
 */
package mg.mgmap.generic.graph.impl5;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;

import mg.mgmap.activity.mgmap.features.routing.RoutingProfile;
import mg.mgmap.generic.graph.Graph;
import mg.mgmap.generic.graph.WayAttributs;
import mg.mgmap.generic.model.MultiPointModel;
import mg.mgmap.generic.model.MultiPointModelImpl;
import mg.mgmap.generic.model.PointModel;
import mg.mgmap.generic.model.PointModelUtil;
import mg.mgmap.generic.util.basic.MGLog;

/**
 * Implementation of the BidirectionalAStar which is an extension of the plain AStar algorithm. This splits a large
 * AStar search in two smaller AStar searches, which bottom line reduces the effort significant.
 * AStar itself is an extension of the Dijkstra algorithm that use a heuristic function to evolve in a directed way.
 */
public class BidirectionalAStar extends DGraphAlgorithm {

    private static final MGLog mgLog = new MGLog(MethodHandles.lookup().lookupClass().getName());

    /** queue of nodeRefs sorted by heuristicCosts (=cost+heuristic), which forms the core of Dijkstra algorithm - relax always the first nodeRef; remove it after relaxing */
    private TreeSet<DNodeRef> prioQueue = null;
    /** given input with performAlgo call */
    protected DApproach sourceApproachModel = null;
    protected DNode source = null;
    /** given input with performAlgo call */
    protected DApproach targetApproachModel = null;
    protected DNode target = null;

    double bestHeuristicValue = Double.MAX_VALUE;
    int bestHeuristicTileIdx = 0;
    int bestHeuristicNodeIdx = -1;
    double bestReverseHeuristicValue = Double.MAX_VALUE;
    int bestReverseHeuristicTileIdx = 0;
    int bestReverseHeuristicNodeIdx = -1;

    AlgorithmStatistics statistics = null; // is initialised from factory
    int matchTileIdx = 0;
    int matchNodeIdx = -1;
    double matchCost = Double.MAX_VALUE;

    int rc = 0;

    public BidirectionalAStar(Graph graph, RoutingProfile routingProfile) {
        super(graph, routingProfile);
    }

    /** Create start entries in prioQueue for a given approach. This avoids the need to connect the approach to the graph. The usage of the bidirectional search helps to avoid the need to temporarily add the approach to the graph. */
    void createStartEntries(DApproach am, boolean reverse){
        DGraphTile dGraphTile = graph.dGraphTileFactory.getDGraphTile(am.tileIdx);
        short wayAttributesIdx = dGraphTile.getNbWayAttributesIdx(am.neighbour1to2);
        WayAttributs wayAttributes = dGraphTile.wayAttributesList.get(wayAttributesIdx);
        boolean is12PrimaryDirection = dGraphTile.isNbPrimaryDirection(am.neighbour1to2);
        int neighbour2to1 = dGraphTile.getNbReverseIdx(am.neighbour1to2);

        createStartEntry(dGraphTile, am, am.node1Idx, neighbour2to1, wayAttributes, !is12PrimaryDirection, reverse);
        createStartEntry(dGraphTile, am, am.node2Idx, am.neighbour1to2, wayAttributes, is12PrimaryDirection, reverse);
    }

    /** Create a start entry in the prioQueue for a given end of an approach. */
    void createStartEntry(DGraphTile dGraphTile, DApproach am, int nodeIdx, int neighbourIdx, WayAttributs wayAttributes, boolean is12PrimaryDirection, boolean reverse){ // neighbourIdx points to nodeIdx
        DNode node = new DNode();
        dGraphTile.getNodeData(node, nodeIdx);
        double distance = PointModelUtil.distance(am.approachNode, node);
        double verDistance = PointModelUtil.verticalDistance(am.approachNode, node);
        verDistance = reverse?-verDistance:verDistance;
        double cost = routingProfile.getCost(wayAttributes, (float)distance, (float)verDistance, is12PrimaryDirection);
        double heuristic = heuristic(reverse,node); // can use normal heuristic, segment relaxing is not used for source and target tile.
//        double heuristic = - 0.999 * cost; // don't use real heuristic here - rather make sure that start entries are settled right at the beginning - this is necessary for optimised settle of whole segments
        int directedNeighbourIdx = reverse?dGraphTile.getNbReverseIdx(neighbourIdx):neighbourIdx;
        int neighbourRefIdx = DGraphTile.findFreeERefIdx();
        DNodeRef ref = DGraphTile.eRefs[neighbourRefIdx].init(am.tileIdx, directedNeighbourIdx, reverse, cost, heuristic);
        dGraphTile.setNdRef(nodeIdx, reverse, (short)neighbourRefIdx ); // store reference on 2 byte - semantically as unsigned short
        prioQueue.add(ref);
        checkMatchCost(dGraphTile, nodeIdx);
    }


    /** Execute the real routing algorithm for given sourceApproachModel and targetApproachModel. Currently, a BidirectionalAStar instance is only on time used to execute performAlgo. */
    public MultiPointModel performAlgo(DApproach sourceApproachModel, DApproach targetApproachModel, double costLimit, AtomicInteger refreshRequired, ArrayList<PointModel> relaxedList){
        prioQueue = new TreeSet<>();
        if (relaxedList != null) relaxedList.clear();
        for (DNodeRef nodeRef : DGraphTile.eRefs){
            nodeRef.setInvalid();
        }


        long tStart = System.currentTimeMillis();
        this.sourceApproachModel = sourceApproachModel;
        source = sourceApproachModel.approachNode;
        this.targetApproachModel = targetApproachModel;
        target = targetApproachModel.approachNode;

        // create start entries for given approaches to initialise the prioQueue
        createStartEntries(sourceApproachModel, false);
        createStartEntries(targetApproachModel, true);

        DNode neighbourNode = new DNode(); // Preallocate object - don't do this in the loop
        boolean prioQueueRefNotFirstReported = false;

        DNodeRef ref = prioQueue.first();

        while (true){ // loop until one of the exit criteria matches
            if (ref.getHeuristicCost() > costLimit/2){ // if costLimit reached
                mgLog.i("exit performAlgo rc=5 cost limit reached: ref.getHeuristicCost()="+ref.getHeuristicCost()+" costLimit/2="+(costLimit/2));
                rc = 5;
                break;
            }

            DGraphTile graphTile = graph.dGraphTileFactory.getDGraphTile(ref.tileIdx);
            int refNeighbourIdx = ref.isReverse()?graphTile.getNbReverseIdx(ref.neighbourIdx):ref.neighbourIdx;
            int nodeIdx = graphTile.getNbNeighbourNodeIdx( refNeighbourIdx );  // node to be relaxed

            if (graphTile.isNdSettled(nodeIdx, !ref.isReverse())){ // reverseRef is settled -> match found
                mgLog.i("exit performAlgo rc=0 matchTileIdx="+matchTileIdx+" matchNodeIdx="+matchNodeIdx);
                rc = 0;
                break;
            }

            if (refreshRequired.get() != 0) {
                mgLog.i("exit performAlgo rc=3 refresh required");
                rc = 3;
                break;
            }

            byte nodeBorder = graphTile.getNdBorder(nodeIdx);
            if (preNodeRelax(graphTile.tileIdx, nodeBorder)) { // lazy expansion of DGraphMulti
                mgLog.i("exit performAlgo rc=4 low memory");
                rc = 4;
                break;
            }

            int neighbourIdx = -1; // start relax all neighbours
            while ((neighbourIdx = (neighbourIdx==-1)?graphTile.getNdNeighbourIdx(nodeIdx):graphTile.getNbNextNeighbourIdx(neighbourIdx)) != -1){
                boolean cont = false;
                double currentCost = ref.getCost();
                int neighbourNodeIdx;
                DGraphTile neighbourGraphTile;
                byte border;
                int directedNeighbourIdx = -1;
                int aNeighbourIdx = neighbourIdx;
                while ( true ){ // try to handle whole segment (with potentially multiple intermediate (two neighbour) nodes, not just single neighbour
                    neighbourNodeIdx = graphTile.getNbNeighbourNodeIdx(aNeighbourIdx);
                    border = graphTile.getNbBorder(aNeighbourIdx);
                    neighbourGraphTile = (border==0)?graphTile:graphTile.neighbourTiles[border];
                    assert (neighbourGraphTile != null):"neighbourGraphTile is null - "+graphTile+" border="+border;
                    if (neighbourGraphTile.isNdSettledOrOneNb(neighbourNodeIdx, ref.isReverse())) { cont = true; break;} // neighbourNode in own direction is already settled? Or dead end? -> abort this path

                    directedNeighbourIdx = ref.isReverse()?graphTile.getNbReverseIdx(aNeighbourIdx):aNeighbourIdx;

                    float costToNeighbour = graphTile.getNbCost(directedNeighbourIdx);
                    if (costToNeighbour < 0){ // cost not yet calculated, so do it now
                        short wayAttributesIdx = graphTile.getNbWayAttributesIdx(directedNeighbourIdx);
                        WayAttributs wayAttributs = (wayAttributesIdx==-1)?null:graphTile.wayAttributesList.get(wayAttributesIdx);
                        float distance = graphTile.getNbDistance(directedNeighbourIdx);
                        float vertDistance = graphTile.getNbVertDistance(directedNeighbourIdx);
                        costToNeighbour = routingProfile.getCost(wayAttributs, distance, vertDistance, graphTile.isNbPrimaryDirection(directedNeighbourIdx));
                        graphTile.setNbCost(directedNeighbourIdx, costToNeighbour);
                    }
                    currentCost += costToNeighbour;

                    if ((source.tileIdx == ref.tileIdx) || (target.tileIdx == ref.tileIdx)) break;
                    int bNeighbourIdx = neighbourGraphTile.oppositeNeighbour(neighbourNodeIdx,graphTile.getNbReverseIdx(aNeighbourIdx));
                    if (bNeighbourIdx == -1) break;
                    aNeighbourIdx = bNeighbourIdx;
                    graphTile.setNdRef(neighbourNodeIdx, ref.isReverse(), directedNeighbourIdx);
                    graphTile.setNdSettled(neighbourNodeIdx, ref.isReverse());
                }
                if (cont) continue; // take next neighbourIdx

                // create new prioQueue entry, if there is currently none or if the current relaxed path has better cost
                int oldNeighbourRefIdx = neighbourGraphTile.getNdRef(neighbourNodeIdx, ref.isReverse());
                if ((oldNeighbourRefIdx == -1) || (DGraphTile.eRefs[oldNeighbourRefIdx].getCost() > currentCost)) { // OK, is better  - create new prioQueue entry
                    if (oldNeighbourRefIdx != -1) { // there is an old prioQueue entry
                        DNodeRef oldDNodeRef = DGraphTile.eRefs[oldNeighbourRefIdx];
                        statistics.removedNodeRefs++;
                        prioQueue.remove(oldDNodeRef);
                        oldDNodeRef.setInvalid();
                    }
                    int neighbourRefIdx = DGraphTile.findFreeERefIdx();
                    if (neighbourRefIdx == -1) {
                        mgLog.e("exit performAlgo rc=6 no free DNodeRef object found");
                        rc = 6;
                        break;
                    }
                    DNodeRef dNodeRef = DGraphTile.eRefs[neighbourRefIdx];
                    //  in case of border transit replace directedNeighbourIdx with the corresponding idx in neighbour tile (needed to find path back)
                    if (border != 0){
                        int neighbourIdxInNeighbourTile = neighbourGraphTile.findNeighbourIdx(neighbourNodeIdx, Border.oppositeBorder(border), nodeIdx);
                        directedNeighbourIdx = ref.isReverse()?neighbourIdxInNeighbourTile:neighbourGraphTile.getNbReverseIdx(neighbourIdxInNeighbourTile);
                        assert (directedNeighbourIdx >= 0);
                    }
                    neighbourGraphTile.getNodeData(neighbourNode, neighbourNodeIdx);
                    dNodeRef.init(neighbourGraphTile.tileIdx, directedNeighbourIdx, ref.isReverse(), currentCost, heuristic(ref.isReverse(), neighbourNode));
                    neighbourGraphTile.setNdRef(neighbourNodeIdx, ref.isReverse(), (short)neighbourRefIdx);

                    if (!prioQueue.add(dNodeRef)){
                        DNodeRef other = prioQueue.ceiling(dNodeRef);
                        mgLog.e("error nodeRef not added: "+dNodeRef+" due to existing entry:: "+other);
                    } else {
                        if (prioQueue.size() > statistics.maxPrioQueueSize) statistics.maxPrioQueueSize = prioQueue.size();
                    }

                    if (dNodeRef.getHeuristicCost() <= ref.getHeuristicCost()) {
                        mgLog.e("tileIdx="+ref.tileIdx+ " nodeIdx="+nodeIdx+ " neighbourNode="+neighbourNode);
                        mgLog.e("Inconsistency detected -- dNodeRef.getHeuristicCost="+dNodeRef.getHeuristicCost()+"  ref.getHeuristicCost="+ref.getHeuristicCost());
                    }
                    checkMatchCost(neighbourGraphTile, neighbourNodeIdx);
                } // create new prioQueue entry
            } // relax neighbours loop

            if (rc != 0){
                break;
            }

            if (ref.isReverse()){
                if ((ref.tileIdx != target.tileIdx) && (ref.getHeuristic() < bestReverseHeuristicValue)){
                    bestReverseHeuristicTileIdx = ref.tileIdx;
                    bestReverseHeuristicNodeIdx = nodeIdx;
                    bestReverseHeuristicValue = ref.getHeuristic();
                }
            } else {
                if ((ref.tileIdx != source.tileIdx) && (ref.getHeuristic() < bestHeuristicValue)){
                    bestHeuristicTileIdx = ref.tileIdx;
                    bestHeuristicNodeIdx = nodeIdx;
                    bestHeuristicValue = ref.getHeuristic();
                }
            }

            graphTile.setNdRef(nodeIdx, ref.isReverse(), ref.neighbourIdx);
            graphTile.setNdSettled(nodeIdx, ref.isReverse());

            DNodeRef lastRef = ref;
            ref = prioQueue.higher(ref);
            prioQueue.remove(lastRef);
            lastRef.setInvalid();

            if (!prioQueue.isEmpty() && (prioQueue.first() != ref)){
                if (!prioQueueRefNotFirstReported){
                    mgLog.e("prioQueue.first() (hcost="+prioQueue.first().getHeuristicCost()+") != ref (hcost="+ref.getHeuristicCost()+")");
                    prioQueueRefNotFirstReported = true;
                }
            }

            if (ref == null) {
                mgLog.w("exit performAlgo rc=2 ref=null, no more nodes to handle, no path found");
                rc = 2;
                break; // no more nodes to handle - no path found
            }
        }

        // generate statistics
        statistics.duration = System.currentTimeMillis() - tStart;
        statistics.matchCost = matchCost;
        for (DGraphTile dGraphTile : graph.dGraphTileFactory.getUsed()){
            dGraphTile.setupStatistic(statistics);
        }
        statistics.prioQueueSize = prioQueue.size();

        MultiPointModelImpl resultPath = new MultiPointModelImpl();
        if (matchTileIdx != 0){
            resultPath = getPath(matchTileIdx, matchNodeIdx, false, sourceApproachModel, true);
            for (PointModel pm : getPath(matchTileIdx, matchNodeIdx, true, targetApproachModel, true)){
                resultPath.addPoint(pm);
            }
        }

        // checkDirectConnect
        if ((sourceApproachModel.tileIdx == targetApproachModel.tileIdx) && (sourceApproachModel.neighbour1to2 == targetApproachModel.neighbour1to2)){
            DGraphTile graphTile = graph.dGraphTileFactory.getDGraphTile(sourceApproachModel.tileIdx); // same tile for source and target
            DNode node1 = new DNode();
            graphTile.getNodeData(node1, sourceApproachModel.node1Idx);

            short wayAttributesIdx = graphTile.getNbWayAttributesIdx(sourceApproachModel.neighbour1to2);
            WayAttributs wayAttributes = graphTile.wayAttributesList.get(wayAttributesIdx);
            float distance = (float)PointModelUtil.distance(source, target);
            float verDistance = PointModelUtil.verticalDistance(source, target);
            boolean primaryDirection = graphTile.isNbPrimaryDirection(sourceApproachModel.neighbour1to2);
            primaryDirection = (PointModelUtil.distance(source, node1) < PointModelUtil.distance(target, node1)) == primaryDirection;
            double directCost = routingProfile.getCost(wayAttributes, distance, verDistance, primaryDirection);
            if (directCost < matchCost){
                resultPath = new MultiPointModelImpl(); // drop calculated route, since direct connection is better
                resultPath.addPoint( source );
                setDuration(graphTile, target, wayAttributesIdx, distance, verDistance);
                resultPath.addPoint( target );
            }
        }

        statistics.resultPathLength = resultPath.size();
        source = null;
        target = null;
        return resultPath;
    }

    double heuristic(boolean reverse, PointModel node){
        double h;
        double hf = routingProfile.heuristic(node, target);
        double hr = routingProfile.heuristic(source, node);
        if (reverse){
            h = (hr - hf) / 2;
        } else {
            h = (hf - hr) / 2;
        }
        return h;
    }

    /**
     * @param baseTileIdx+baseNodeIdx specify the matchNode (or bestHeuristicNode), from where the path shell be taken
     * @param reverse gives the direction
     * @param approachModel gives the abortion criteria
     * @param calcDuration is done only for matchNode, not for (temporary) bestPath
     */
    @SuppressWarnings({"ConstantValue"})
    public MultiPointModelImpl getPath(int baseTileIdx, int baseNodeIdx, boolean reverse, DApproach approachModel, boolean calcDuration){
        MultiPointModelImpl path = new MultiPointModelImpl();

        if ((baseTileIdx != 0) && (baseNodeIdx != -1)){
            DGraphTile baseGraphTile = graph.dGraphTileFactory.getDGraphTile(baseTileIdx);
            DNode node = baseGraphTile.getNode(baseNodeIdx);

            DGraphTile graphTile;
            int neighbourIdx;
            if (reverse){
                while (true){ // for reverse direction we go from matchNode+1 to the taget
                    graphTile = graph.dGraphTileFactory.getDGraphTile(node.tileIdx);
                    int refIdx = graphTile.getNdRef(node.nodeIdx, reverse);
                    neighbourIdx = graphTile.isNdSettled(node.nodeIdx,reverse)?refIdx:DGraphTile.eRefs[refIdx].neighbourIdx;

                    if ((approachModel.tileIdx == node.tileIdx) && ((approachModel.node1Idx == node.nodeIdx) || (approachModel.node2Idx == node.nodeIdx))) break;

                    int neighbourNodeIdx = graphTile.getNbNeighbourNodeIdx(neighbourIdx);
                    byte border = graphTile.getNbBorder(neighbourIdx);
                    DGraphTile neighbourNodeGraphTile = graphTile.neighbourTiles[border];
                    DNode neighbourNode = neighbourNodeGraphTile.getNode(neighbourNodeIdx);
                    if (calcDuration) setDuration(graphTile, neighbourNode, neighbourIdx);
                    path.addPoint( neighbourNode);

                    node = neighbourNode;
                }

                if (calcDuration) setDuration(graphTile, target, graphTile.getNbWayAttributesIdx(neighbourIdx), (float)PointModelUtil.distance(node, target), PointModelUtil.verticalDistance(node, target));
                path.addPoint( target );

            } else { // none reverse
                while (true){ // for the none reverse direction we go backwards from the matchNode to the source
                    graphTile = graph.dGraphTileFactory.getDGraphTile(node.tileIdx);
                    int refIdx = graphTile.getNdRef(node.nodeIdx, reverse);
                    neighbourIdx = graphTile.isNdSettled(node.nodeIdx,reverse)?refIdx:DGraphTile.eRefs[refIdx].neighbourIdx;

                    if ((approachModel.tileIdx == node.tileIdx) && ((approachModel.node1Idx == node.nodeIdx) || (approachModel.node2Idx == node.nodeIdx))) break;

                    if (calcDuration) setDuration(graphTile, node, neighbourIdx);
                    path.addPoint( 0, node );

                    int reverseNeighbourIdx = graphTile.getNbReverseIdx(neighbourIdx);
                    int neighbourNodeIdx = graphTile.getNbNeighbourNodeIdx(reverseNeighbourIdx);
                    byte border = graphTile.getNbBorder(reverseNeighbourIdx);
                    DGraphTile neighbourNodeGraphTile = graphTile.neighbourTiles[border];
                    node = neighbourNodeGraphTile.getNode(neighbourNodeIdx);
                }

                if (calcDuration) setDuration(graphTile, node, graphTile.getNbWayAttributesIdx(neighbourIdx), (float)PointModelUtil.distance(source, node), PointModelUtil.verticalDistance(source, node));
                path.addPoint( 0, node );
                source.setTimestamp(0);
                path.addPoint( 0, source );
            }
        }
        return path;
    }

    void setDuration(DGraphTile graphTile, DNode node, int neighbourIdx){
        short wayAttributesIdx = graphTile.getNbWayAttributesIdx(neighbourIdx);
        setDuration(graphTile, node, wayAttributesIdx, graphTile.getNbDistance(neighbourIdx), graphTile.getNbVertDistance(neighbourIdx));
    }
    void setDuration(DGraphTile graphTile, DNode node, short wayAttributesIdx, float distance, float vertDistance){
        WayAttributs wayAttributs = (wayAttributesIdx==-1)?null:graphTile.wayAttributesList.get(wayAttributesIdx);
        long duration = routingProfile.getDuration(wayAttributs, distance, vertDistance);
        node.setTimestamp(duration);
    }


    public ArrayList<MultiPointModel> getBestPath(){
        ArrayList<MultiPointModel> paths = new ArrayList<>();
        if (source != null){ // performAlgo is in progress - after leaving the path data are reset due to put to persistent cache
            paths.add(getPath(bestHeuristicTileIdx, bestHeuristicNodeIdx, false, sourceApproachModel, false));
            paths.add(getPath(bestReverseHeuristicTileIdx, bestReverseHeuristicNodeIdx, true, targetApproachModel, false));
        }
        return paths;
    }

    public String getResult(){
        String res = "\n"+((matchTileIdx == 0)?"no path found":"target path found") +"  tiles="+graph.getTileCount();
        res += graph.dGraphTileFactory.renewStatistics().toString();
        return res;
    }

    void checkMatchCost(DGraphTile dGraphTile, int nodeIdx){
        if (nodeIdx == -1) return;
        if (dGraphTile.isNdSettled(nodeIdx,false) || dGraphTile.isNdSettled(nodeIdx,true)) return; // if one direction is already settled, then this neighbourNode is no better "matchNode" than current (relaxing) node
        int fwRef = dGraphTile.getNdRef(nodeIdx, false);
        int rvRef = dGraphTile.getNdRef(nodeIdx, true);
        if ((fwRef != -1) && (rvRef != -1)){
            double nodeMatchCost = DGraphTile.eRefs[fwRef].getCost() + DGraphTile.eRefs[rvRef].getCost();
            if (nodeMatchCost < matchCost){
                matchTileIdx = dGraphTile.tileIdx;
                matchNodeIdx = nodeIdx;
                matchCost = nodeMatchCost;
                mgLog.d("matchTileIdx="+matchTileIdx+" matchNodeIdx="+matchNodeIdx+" matchCost="+nodeMatchCost);
            }
        }
    }


}
