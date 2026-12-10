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
import java.util.Locale;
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
 * Implementation of the Dijkstra algorithm.
 */
public class BidirectionalAStar extends DGraphAlgorithm {

    private static final MGLog mgLog = new MGLog(MethodHandles.lookup().lookupClass().getName());

    private TreeSet<DNodeRef> prioQueue = null;
    protected DApproach sourceApproachModel = null;
    protected DNode source = null;
    protected DApproach targetApproachModel = null;
    protected DNode target = null;

    double bestHeuristicValue = Double.MAX_VALUE;
    DNode bestHeuristicNode = new DNode();
    double bestReverseHeuristicValue = Double.MAX_VALUE;
    DNode bestReverseHeuristicNode = new DNode();

    AlgorithmStatistics statistics = null; // is initialized from factory
    DNode matchNode = null;
    double matchCost = Double.MAX_VALUE;

    int rc = 0;

    public BidirectionalAStar(Graph graph, RoutingProfile routingProfile) {
        super(graph, routingProfile);
    }

    void createStartEntries(DApproach am, boolean reverse){
        DGraphTile dGraphTile = graph.dGraphTileFactory.getDGraphTile(am.tileIdx);
        short wayAttributesIdx = dGraphTile.getNbWayAttributesIdx(am.neighbour1to2);
        WayAttributs wayAttributes = dGraphTile.wayAttributesList.get(wayAttributesIdx);
        boolean is12PrimaryDirection = dGraphTile.isNbPrimaryDirection(am.neighbour1to2);
        short neighbour2to1 = dGraphTile.getNbReverseIdx(am.neighbour1to2);

        createStartEntry(dGraphTile, am, am.node1Idx, neighbour2to1, wayAttributes, !is12PrimaryDirection, reverse);
        createStartEntry(dGraphTile, am, am.node2Idx, am.neighbour1to2, wayAttributes, is12PrimaryDirection, reverse);
    }

    void createStartEntry(DGraphTile dGraphTile, DApproach am, short nodeIdx, short neighbourIdx, WayAttributs wayAttributes, boolean is12PrimaryDirection, boolean reverse){ // neighbourIdx points to nodeIdx
        DNode node = new DNode();
        dGraphTile.getNodeData(node, nodeIdx);
        double distance = PointModelUtil.distance(am.approachNode, node);
        double verDistance = PointModelUtil.verticalDistance(am.approachNode, node);
        verDistance = reverse?-verDistance:verDistance;
        double cost = routingProfile.getCost(wayAttributes, (float)distance, (float)verDistance, is12PrimaryDirection);
        double heuristic = - 0.999 * cost; // don't use real heuristic here - rather make sure that start entries are settled right at the beginning - this is necessary for optimised settle of whole segments
        short directedNeighbourIdx = reverse?dGraphTile.getNbReverseIdx(neighbourIdx):neighbourIdx;
        int neighbourRefIdx = DGraphTile.findFreeERefIdx();
        DNodeRef ref = DGraphTile.eRefs[neighbourRefIdx].init(am.tileIdx, directedNeighbourIdx, reverse, cost, heuristic);
        dGraphTile.setNdRef(nodeIdx, reverse, (short)neighbourRefIdx ); // store reference on 2 byte - semantically as unsigned short
        prioQueue.add(ref);
        checkMatchCost(dGraphTile, nodeIdx);
    }



    public MultiPointModel performAlgo(DApproach sourceApproachModel, DApproach targetApproachModel, double costLimit, AtomicInteger refreshRequired, ArrayList<PointModel> relaxedList){
        prioQueue = new TreeSet<>();
        if (relaxedList != null) relaxedList.clear();
        for (DNodeRef nodeRef : DGraphTile.eRefs){
            nodeRef.setInvalid();
        }

        matchNode = new DNode();

        long tStart = System.currentTimeMillis();
        this.sourceApproachModel = sourceApproachModel;
        source = sourceApproachModel.approachNode;
        this.targetApproachModel = targetApproachModel;
        target = targetApproachModel.approachNode;

        createStartEntries(sourceApproachModel, false);
        createStartEntries(targetApproachModel, true);

        DNodeRef ref = prioQueue.first();

        DNode node = new DNode();
        DNode neighbourNode = new DNode();
        boolean prioQueueRefNotFirstReported = false;

        while (true){
            if (ref.getHeuristicCost() > costLimit/2){ // if costLimit reached
                mgLog.i("exit performAlgo rc=5 cost limit reached: ref.getHeuristicCost()="+ref.getHeuristicCost()+" costLimit/2="+(costLimit/2));
                rc = 5;
                break;
            }

            DGraphTile graphTile = graph.dGraphTileFactory.getDGraphTile(ref.tileIdx);
            short refNeighbourIdx = ref.isReverse()?graphTile.getNbReverseIdx(ref.neighbourIdx):ref.neighbourIdx;
            short nodeIdx = graphTile.getNbNeighbourNodeIdx( refNeighbourIdx );
            graphTile.getNodeData(node, nodeIdx); // node to be relaxed

            if (graphTile.isNdSettled(nodeIdx, !ref.isReverse())){ // reverseRef is settled -> match found
                mgLog.w("exit performAlgo rc=0 refNode="+node+" matchNode="+matchNode);
                rc = 0;
                break;
            }

            if (refreshRequired.get() != 0) {
                mgLog.i("exit performAlgo rc=3 refresh required");
                rc = 3;
                break;
            }

            byte nodeBorder = graphTile.getNdBorder(nodeIdx);
            if (preNodeRelax(node, nodeBorder)) { // add lazy expansion of GGraphMulti
                mgLog.i("exit performAlgo rc=4 low memory");
                rc = 4;
                break;
            }

            short neighbourIdx = -1; // start relax all neighbours
            while ((neighbourIdx = (neighbourIdx==-1)?graphTile.getNdNeighbourIdx(nodeIdx):graphTile.getNbNextNeighbourIdx(neighbourIdx)) != -1){
                boolean cont = false;
                double currentCost = ref.getCost();
                short neighbourNodeIdx;
                DGraphTile neighbourGraphTile;
                byte border;
                short directedNeighbourIdx = -1;
                short aNeighbourIdx = neighbourIdx;
                while ( true ){ // try to handle whole segment, not just single neighbour
                    neighbourNodeIdx = graphTile.getNbNeighbourNodeIdx(aNeighbourIdx);
                    border = graphTile.getNbBorder(aNeighbourIdx);
                    neighbourGraphTile = (border==0)?graphTile:graphTile.neighbourTiles[border];
                    assert (neighbourGraphTile != null):"neighbourGraphTile is null - "+graphTile+" border="+border;
                    if (neighbourGraphTile.isNdSettledOrOneNb(neighbourNodeIdx, ref.isReverse())) { cont = true; break;} // neighbourNode in own direction is already settled? Or dead end?

                    directedNeighbourIdx = ref.isReverse()?graphTile.getNbReverseIdx(aNeighbourIdx):aNeighbourIdx;

                    float costToNeighbour = graphTile.getNbCost(directedNeighbourIdx);
                    if (costToNeighbour < 0){
                        short wayAttributesIdx = graphTile.getNbWayAttributesIdx(directedNeighbourIdx);
                        WayAttributs wayAttributs = (wayAttributesIdx==-1)?null:graphTile.wayAttributesList.get(wayAttributesIdx);
                        float distance = graphTile.getNbDistance(directedNeighbourIdx);
                        float vertDistance = graphTile.getNbVertDistance(directedNeighbourIdx);
                        costToNeighbour = routingProfile.getCost(wayAttributs, distance, vertDistance, graphTile.isNbPrimaryDirection(directedNeighbourIdx));
                        graphTile.setNbCost(directedNeighbourIdx, costToNeighbour);
                    }
                    currentCost += costToNeighbour;

                    if ((source.tileIdx == target.tileIdx) && (target.tileIdx == ref.tileIdx)) break;
                    short bNeighbourIdx = neighbourGraphTile.oppositeNeighbour(neighbourNodeIdx,graphTile.getNbReverseIdx(aNeighbourIdx));
                    if (bNeighbourIdx == -1) break;
                    aNeighbourIdx = bNeighbourIdx;
                    graphTile.setNdRef(neighbourNodeIdx, ref.isReverse(), directedNeighbourIdx);
                    graphTile.setNdSettled(neighbourNodeIdx, ref.isReverse());
                }
                if (cont) continue; // take next neighbourIdx

                // create new prioQueue entry, if there is currently none or if the current relaxed path has better cost
                short oldNeighbourRefIdx = neighbourGraphTile.getNdRef(neighbourNodeIdx, ref.isReverse());
                if ((oldNeighbourRefIdx == -1) || (DGraphTile.eRefs[DGraphTile.eRefIdx(oldNeighbourRefIdx)].getCost() > currentCost)) { // OK, is better  - create new prioQueue entry
                    if (oldNeighbourRefIdx != -1) { // there is an old prioQueue entry
                        DNodeRef oldDNodeRef = DGraphTile.eRefs[DGraphTile.eRefIdx(oldNeighbourRefIdx)];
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
                        short neighbourIdxInNeighbourTile = neighbourGraphTile.findNeighbourIdx(neighbourNodeIdx, Border.oppositeBorder(border), node);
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
                        mgLog.e("node="+node+ " neighbourNode="+neighbourNode);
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
                    bestReverseHeuristicNode.init(node);
                    bestReverseHeuristicValue = ref.getHeuristic();
//                    mgLog.d(String.format(Locale.ENGLISH, "bestReverseHeuristicValue=%.4f %s",bestReverseHeuristicValue, bestReverseHeuristicNode));
                }
            } else {
                if ((ref.tileIdx != source.tileIdx) && (ref.getHeuristic() < bestHeuristicValue)){
                    bestHeuristicNode.init(node);
                    bestHeuristicValue = ref.getHeuristic();
//                    mgLog.d(String.format(Locale.ENGLISH, "bestHeuristicValue=%.4f %s",bestHeuristicValue, bestHeuristicNode));
                }
            }

            graphTile.setNdRef(nodeIdx, ref.isReverse(), ref.neighbourIdx);
            graphTile.setNdSettled(nodeIdx, ref.isReverse());

            DNodeRef lastRef = ref;
            ref = prioQueue.higher(ref);
            prioQueue.remove(lastRef);
            lastRef.setInvalid();

            if (prioQueue.first() != ref){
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
        if (matchNode.tileIdx != 0){
            resultPath = getPath(matchNode, false, sourceApproachModel);
            for (PointModel pm : getPath(matchNode, true, targetApproachModel)){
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

    @SuppressWarnings({"ConstantValue"})
    public MultiPointModelImpl getPath(DNode baseNode, boolean reverse, DApproach approachModel){
        MultiPointModelImpl path = new MultiPointModelImpl();

        if ((baseNode != null) && (baseNode.nodeIdx != -1)){
            DGraphTile baseGraphTile = graph.dGraphTileFactory.getDGraphTile(baseNode.tileIdx);
            DNode node = baseGraphTile.getNode(baseNode.nodeIdx);

            DGraphTile graphTile;
            short neighbourIdx;
            if (reverse){
                while (true){
                    graphTile = graph.dGraphTileFactory.getDGraphTile(node.tileIdx);
                    short refIdx = graphTile.getNdRef(node.nodeIdx, reverse);
                    neighbourIdx = graphTile.isNdSettled(node.nodeIdx,reverse)?refIdx:DGraphTile.eRefs[DGraphTile.eRefIdx(refIdx)].neighbourIdx;

                    if ((approachModel.tileIdx == node.tileIdx) && ((approachModel.node1Idx == node.nodeIdx) || (approachModel.node2Idx == node.nodeIdx))) break;

                    short neighbourNodeIdx = graphTile.getNbNeighbourNodeIdx(neighbourIdx);
                    short border = graphTile.getNbBorder(neighbourIdx);
                    DGraphTile neighbourNodeGraphTile = graphTile.neighbourTiles[border];
                    DNode neighbourNode = neighbourNodeGraphTile.getNode(neighbourNodeIdx);
                    setDuration(graphTile, neighbourNode, neighbourIdx);
                    path.addPoint( neighbourNode);

                    node = neighbourNode;
                }

                setDuration(graphTile, target, graphTile.getNbWayAttributesIdx(neighbourIdx), (float)PointModelUtil.distance(node, target), PointModelUtil.verticalDistance(node, target));
                path.addPoint( target );

            } else { // none reverse
                while (true){
                    graphTile = graph.dGraphTileFactory.getDGraphTile(node.tileIdx);
                    short refIdx = graphTile.getNdRef(node.nodeIdx, reverse);
                    neighbourIdx = graphTile.isNdSettled(node.nodeIdx,reverse)?refIdx:DGraphTile.eRefs[DGraphTile.eRefIdx(refIdx)].neighbourIdx;

                    if ((approachModel.tileIdx == node.tileIdx) && ((approachModel.node1Idx == node.nodeIdx) || (approachModel.node2Idx == node.nodeIdx))) break;

                    setDuration(graphTile, node, neighbourIdx);
                    path.addPoint( 0, node );

                    short reverseNeighbourIdx = graphTile.getNbReverseIdx(neighbourIdx);
                    short neighbourNodeIdx = graphTile.getNbNeighbourNodeIdx(reverseNeighbourIdx);
                    byte border = graphTile.getNbBorder(reverseNeighbourIdx);
                    DGraphTile neighbourNodeGraphTile = graphTile.neighbourTiles[border];
                    node = neighbourNodeGraphTile.getNode(neighbourNodeIdx);
                }

                setDuration(graphTile, node, graphTile.getNbWayAttributesIdx(neighbourIdx), (float)PointModelUtil.distance(source, node), PointModelUtil.verticalDistance(source, node));
                path.addPoint( 0, node );
                source.setTimestamp(0);
                path.addPoint( 0, source );
            }
        }
        return path;
    }

    void setDuration(DGraphTile graphTile, DNode node, short neighbourIdx){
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
            paths.add(getPath(bestHeuristicNode, false, sourceApproachModel));
            paths.add(getPath(bestReverseHeuristicNode, true, targetApproachModel));
            mgLog.d(String.format(Locale.ENGLISH, "best heuristic remaining distance: %.1f", PointModelUtil.distance(bestHeuristicNode, bestReverseHeuristicNode)));
        }
        return paths;
    }

    public String getResult(){
        String res = "\n"+((matchNode.tileIdx == 0)?"no path found":"target path found") +"  tiles="+graph.getTileCount();
        res += graph.dGraphTileFactory.renewStatistics().toString();
        return res;
    }

    void checkMatchCost(DGraphTile dGraphTile, short nodeIdx){
        if (nodeIdx == -1) return;
        if (dGraphTile.isNdSettled(nodeIdx,false) || dGraphTile.isNdSettled(nodeIdx,true)) return; // if one direction is already settled, then this neighbourNode is no better "matchNode" than current (relaxing) node
        short fwRef = dGraphTile.getNdRef(nodeIdx, false);
        short rvRef = dGraphTile.getNdRef(nodeIdx, true);
        if ((fwRef != -1) && (rvRef != -1)){
            double nodeMatchCost = DGraphTile.eRefs[DGraphTile.eRefIdx(fwRef)].getCost() + DGraphTile.eRefs[DGraphTile.eRefIdx(rvRef)].getCost();
            if (nodeMatchCost < matchCost){
                matchNode.tileIdx = dGraphTile.tileIdx;
                matchNode.nodeIdx = nodeIdx;
                matchCost = nodeMatchCost;
                mgLog.d("matchNode="+matchNode.tileIdx+","+matchNode.nodeIdx+" matchCost="+nodeMatchCost);
            }
        }
    }


}
