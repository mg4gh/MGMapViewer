package mg.mgmap.generic.graph.impl5;

import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Locale;

import mg.mgmap.generic.model.PointModelUtil;
import mg.mgmap.generic.model.WriteablePointModel;
import mg.mgmap.generic.model.WriteablePointModelImpl;
import mg.mgmap.generic.util.basic.LaLo;
import mg.mgmap.generic.util.basic.MGLog;

public class DTileConnector {

    private static final MGLog mgLog = new MGLog(MethodHandles.lookup().lookupClass().getName());

    /** symmetric connect dGraphTile1 and dGraphTile2  */
    static void connect(DGraphTile dGraphTile1, DGraphTile dGraphTile2, boolean horizontal) { // horizontal true: dGraphTile1 is left, dGraphTile2 is right - false: dGraphTile1 is above, dGraphTile2 is below
        if ((dGraphTile1 == null) || (dGraphTile2 == null)) return; // cannot connect yet
        assert (horizontal ? (dGraphTile1.tile.tileX + 1 == dGraphTile2.tile.tileX) : (dGraphTile1.tile.tileY + 1 == dGraphTile2.tile.tileY));

        if ((dGraphTile1.neighbourConnected & (horizontal ? Border.BORDER_NODE_EAST : Border.BORDER_NODE_SOUTH)) != 0) { // tile1 has already neighbours at this border
            if ((dGraphTile2.neighbourConnected & (horizontal ? Border.BORDER_NODE_WEST : Border.BORDER_NODE_NORTH)) != 0) { // tile2 has also already neighbours at this border
                // okay, both are already connected
                mgLog.v("both already connected "+dGraphTile1+" "+dGraphTile2);
            } else {
                // tile1 is connected, but not tile2
                connectFromTo(dGraphTile1, horizontal ? Border.BORDER_NODE_EAST : Border.BORDER_NODE_SOUTH, dGraphTile2);
            }
        } else {
            if ((dGraphTile2.neighbourConnected & (horizontal ? Border.BORDER_NODE_WEST : Border.BORDER_NODE_NORTH)) != 0) { // tile2 has also already neighbours at this border
                // tile2 is connected, but not tile1
                connectFromTo(dGraphTile2, horizontal ? Border.BORDER_NODE_WEST : Border.BORDER_NODE_NORTH, dGraphTile1);
            } else { // both unconnected
                connectUnconnected(dGraphTile1, dGraphTile2, horizontal);
            }
        }
        dGraphTile1.neighbourTiles[horizontal ? Border.BORDER_NODE_EAST : Border.BORDER_NODE_SOUTH] = dGraphTile2;
        dGraphTile2.neighbourTiles[horizontal ? Border.BORDER_NODE_WEST : Border.BORDER_NODE_NORTH] = dGraphTile1;
    }

    //* take over neighbour relations from dGraphTile1 to dGraphTile2 at given border */
    static void connectFromTo(DGraphTile dGraphTileFrom, byte border, DGraphTile dGraphTileTo){
        for (short nodeIdx=0; nodeIdx < dGraphTileFrom.maxNodeCnt; nodeIdx++){
            if (dGraphTileFrom.isNdValid(nodeIdx) && ((dGraphTileFrom.getNdBorder(nodeIdx) & border) != 0)){ // node is valid and relevant for given border
                int neighbourIdx = dGraphTileFrom.getNdNeighbourIdx(nodeIdx);
                while (neighbourIdx != -1){
                    if (dGraphTileFrom.getNbBorder(neighbourIdx) == border) {
                        // okay, found relevant neighbour, copy to dGraphTileTo
                        unidirectionalConnect(dGraphTileFrom, nodeIdx, neighbourIdx, border, dGraphTileTo);
                    }
                    neighbourIdx = dGraphTileFrom.getNbNextNeighbourIdx(neighbourIdx);
                }
            }
        }
        dGraphTileTo.neighbourConnected |= Border.oppositeBorder(border);
        dGraphTileTo.graphModified = true;
    }

    static void connectUnconnected(DGraphTile dGraphTile1, DGraphTile dGraphTile2, boolean horizontal) { // horizontal true: dGraphTile1 is left, dGraphTile2 is right - false: dGraphTile1 is above, dGraphTile2 is below
        if ((dGraphTile1.neighbourTiles[horizontal? Border.BORDER_NODE_EAST: Border.BORDER_NODE_SOUTH] != null) ||
                (dGraphTile2.neighbourTiles[horizontal? Border.BORDER_NODE_WEST: Border.BORDER_NODE_NORTH] != null)){ // inconsistency detected!!!!
            mgLog.e("connectTiles failed"+dGraphTile1.tile.tileX+","+dGraphTile1.tile.tileY+" "+dGraphTile2.tile.tileX+","+dGraphTile2.tile.tileY+" "+horizontal);
            mgLog.e("found="+dGraphTile1.neighbourTiles[horizontal? Border.BORDER_NODE_EAST: Border.BORDER_NODE_SOUTH]+" expected="+dGraphTile2);
            mgLog.e("found="+dGraphTile2.neighbourTiles[horizontal? Border.BORDER_NODE_WEST: Border.BORDER_NODE_NORTH]+" expected="+dGraphTile1);
            throw new IllegalArgumentException("inconsistent neighbour tiles - check logfile for more details.");
        }

        ArrayList<Integer> borderNodeIndexes1 = new ArrayList<>();
        short connectAt = horizontal? (short) LaLo.d2md(dGraphTile1.bBox.maxLongitude-dGraphTile1.bBox.minLongitude) : 0;
        for (int idx=0; idx < dGraphTile1.initialNodeCnt; idx++){
            short dLx = horizontal?dGraphTile1.getNdDLo(idx):dGraphTile1.getNdDLa(idx);
            if (dLx == connectAt){
                borderNodeIndexes1.add(idx);
            }
        }
        ArrayList<Integer> borderNodeIndexes2 = new ArrayList<>();
        connectAt = horizontal? 0 : (short) LaLo.d2md(dGraphTile2.bBox.maxLatitude-dGraphTile2.bBox.minLatitude);
        for (int idx=0; idx < dGraphTile2.initialNodeCnt; idx++){
            short dLx = horizontal?dGraphTile2.getNdDLo(idx):dGraphTile2.getNdDLa(idx);
            if (dLx == connectAt){
                borderNodeIndexes2.add(idx);
            }
        }
        final ArrayList<Integer> remainingNodeIndexes1 = new ArrayList<>(borderNodeIndexes1);
        final ArrayList<Integer> remainingNodeIndexes2 = new ArrayList<>(borderNodeIndexes2);
        double mdThreshold = LaLo.d2md((horizontal)? PointModelUtil.latitudeDistance(Config.CONNECT_THRESHOLD_METER):PointModelUtil.longitudeDistance(Config.CONNECT_THRESHOLD_METER, dGraphTile1.bBox.minLatitude));
        int connectCnt = 0;
        for (Integer idx1 : borderNodeIndexes1){
            for (Integer idx2 : borderNodeIndexes2){
                if (Math.abs(horizontal?(dGraphTile1.getNdDLa(idx1)-dGraphTile2.getNdDLa(idx2)):(dGraphTile1.getNdDLo(idx1)-dGraphTile2.getNdDLo(idx2))) <= mdThreshold){
                    bidirectionalConnect(dGraphTile1, idx1, dGraphTile2, idx2, horizontal);
                    remainingNodeIndexes1.remove(idx1); // remove Short object with value idx1 (not with list index idx1)
                    remainingNodeIndexes2.remove(idx2); // remove Short object with value idx2 (not with list index idx2)
                    connectCnt++;
                }
            }
        }
        mgLog.d("connectCnt="+connectCnt);

        if ((!remainingNodeIndexes1.isEmpty()) && ((!remainingNodeIndexes2.isEmpty()))){
            WriteablePointModel approachPoint = new WriteablePointModelImpl();
            ArrayList<Integer> stillRemainingNodes1 = new ArrayList<>(remainingNodeIndexes1);
            ArrayList<Integer> stillRemainingNodes2 = new ArrayList<>(remainingNodeIndexes2);
            mgLog.v(remainingNodeIndexes1::toString);
            mgLog.v(remainingNodeIndexes2::toString);
            for (Integer nodeIdx1 : remainingNodeIndexes1){
                double node1Lat = dGraphTile1.getNdLat(nodeIdx1);
                double node1Lon = dGraphTile1.getNdLon(nodeIdx1);
                int neighbourIdx1 = dGraphTile1.getNdNeighbourIdx(nodeIdx1);
                int neighbourNodeIdx1 = dGraphTile1.getNbNeighbourNodeIdx(neighbourIdx1);
                int nextNeighbourIdx1 = dGraphTile1.getNbNextNeighbourIdx(neighbourIdx1);
                if (nextNeighbourIdx1 == -1){ // ok, just countNeighbours==1
                    double neighbourNode1Lat = dGraphTile1.getNdLat(neighbourNodeIdx1);
                    double neighbourNode1Lon = dGraphTile1.getNdLon(neighbourNodeIdx1);

                    for (Integer nodeIdx2 : remainingNodeIndexes2) {
                        double node2Lat = dGraphTile2.getNdLat(nodeIdx2);
                        double node2Lon = dGraphTile2.getNdLon(nodeIdx2);
                        int neighbourIdx2 = dGraphTile2.getNdNeighbourIdx(nodeIdx2);
                        int neighbourNodeIdx2 = dGraphTile2.getNbNeighbourNodeIdx(neighbourIdx2);
                        int nextNeighbourIdx2 = dGraphTile2.getNbNextNeighbourIdx(neighbourIdx2);
                        if (nextNeighbourIdx2 == -1){ // ok, also just countNeighbours==1
                            double neighbourNode2Lat = dGraphTile2.getNdLat(neighbourNodeIdx2);
                            double neighbourNode2Lon = dGraphTile2.getNdLon(neighbourNodeIdx2);

                            double distance = PointModelUtil.distance(node1Lat, node1Lon, node2Lat, node2Lon);
                            if (distance < Config.CONNECT_THRESHOLD_METER*20){
                                if (!PointModelUtil.findApproach(node1Lat, node1Lon, neighbourNode1Lat, neighbourNode1Lon, 0, 0, neighbourNode2Lat, neighbourNode2Lon, 0, 0, approachPoint, 0)) continue;
                                if (PointModelUtil.distance(approachPoint.getLat(), approachPoint.getLon(), node1Lat, node1Lon) > Config.CONNECT_THRESHOLD_METER) continue;
                                if (!PointModelUtil.findApproach(node2Lat, node2Lon, neighbourNode1Lat, neighbourNode1Lon, 0, 0, neighbourNode2Lat, neighbourNode2Lon, 0, 0, approachPoint, 0)) continue;
                                if (PointModelUtil.distance(approachPoint.getLat(), approachPoint.getLon(), node2Lat, node2Lon) > Config.CONNECT_THRESHOLD_METER) continue;
                                mgLog.d(()->String.format(Locale.ENGLISH,"OK, connect: node1=%.6f,%.6f node2=%.6f,%.6f", node1Lat, node1Lon, node2Lat, node2Lon));
                                bidirectionalConnect(dGraphTile1, nodeIdx1, dGraphTile2, nodeIdx2, horizontal);
                                stillRemainingNodes1.remove(nodeIdx1);
                                stillRemainingNodes2.remove(nodeIdx2);
                            }
                        }
                    }
                }
            }
            remainingNodeIndexes1.clear();
            remainingNodeIndexes1.addAll(stillRemainingNodes1);
            remainingNodeIndexes2.clear();
            remainingNodeIndexes2.addAll(stillRemainingNodes2);
        }
        if ((!remainingNodeIndexes1.isEmpty()) || ((!remainingNodeIndexes2.isEmpty()))){
            mgLog.d(()->"remainings1 " + remainingNodeIndexes1);
            mgLog.d(()->"remainings2 " + remainingNodeIndexes2);
        }
        dGraphTile1.neighbourConnected |= horizontal? Border.BORDER_NODE_EAST: Border.BORDER_NODE_SOUTH;
        dGraphTile2.neighbourConnected |= horizontal? Border.BORDER_NODE_WEST: Border.BORDER_NODE_NORTH;
        dGraphTile1.graphModified = true;
        dGraphTile2.graphModified = true;
    }


    /**
     * Asymmetric operation, remove all references to dGraphTile and its nodes (so garbage collector can remove it)
     * @param dGraphTile tile that should not longer be connected
     * @param border border of tile where neighbourTile should not longer reference to the tile or nodes of the tile
     */
    static void disconnect(DGraphTile dGraphTile, byte border){
        DGraphTile neighbourTile = dGraphTile.neighbourTiles[border];
        if (neighbourTile == null) return; // nothing to do
        byte neighboursBorder = Border.oppositeBorder(border);
        neighbourTile.neighbourTiles[neighboursBorder] = null;
    }



    // Use this only for connect of different tiles - tile1 left/up , tile2 right/down
    public static void bidirectionalConnect(DGraphTile tile1, int nodeIdx1, DGraphTile tile2, int nodeIdx2, boolean horizontal){
        int newNeighbourIdxTile1 = tile1.findFreeInterconnectNeighbour();
        int newNeighbourIdxTile2 = tile2.findFreeInterconnectNeighbour();

        float distance = (float)PointModelUtil.distance(tile1.getNdLat(nodeIdx1), tile1.getNdLon(nodeIdx1), tile2.getNdLat(nodeIdx2), tile2.getNdLon(nodeIdx2));
        float vertDistance = PointModelUtil.verticalDistance(tile1.getNdEle(nodeIdx1), tile2.getNdEle(nodeIdx2));
        byte flags = (byte)(DGraphTile.NB_FLAG_VALID | DGraphTile.NB_FLAG_PRIMARY_DIRECTION);
        byte border = horizontal? Border.BORDER_NODE_EAST: Border.BORDER_NODE_SOUTH;
        byte oppositeBorder = Border.oppositeBorder(border);

        int nextNeighbourIdx1 = tile1.getNdNeighbourIdx(nodeIdx1);
        tile1.addNeighbourAt(newNeighbourIdxTile1, nodeIdx2, nextNeighbourIdx1,(short)-1, border, flags, distance, vertDistance);
        tile1.setNdNeighbourIdx(nodeIdx1, newNeighbourIdxTile1);
        tile1.addNeighbour(nodeIdx1,(short)-1,(short)-1, oppositeBorder, flags, distance, -vertDistance); // add reverse neighbour

        int nextNeighbourIdx2 = tile2.getNdNeighbourIdx(nodeIdx2);
        tile2.addNeighbourAt(newNeighbourIdxTile2, nodeIdx1, nextNeighbourIdx2,(short)-1, oppositeBorder, flags, distance, -vertDistance);
        tile2.setNdNeighbourIdx(nodeIdx2, newNeighbourIdxTile2);
        tile2.addNeighbour(nodeIdx2,(short)-1,(short)-1, border, flags, distance, vertDistance); // add reverse neighbour
    }

    /** Takeover neighbour relationship from tile1 nodeIdx1 neighbourIdx1 to tile2 */
    public static void unidirectionalConnect(DGraphTile tile1, int nodeIdx1, int neighbourIdx1, byte border, DGraphTile tile2){
        int neighbourIdxTile2 = tile2.findFreeInterconnectNeighbour();
        int nodeIdx2 = tile1.getNbNeighbourNodeIdx(neighbourIdx1);

        float distance = tile1.getNbDistance(neighbourIdx1);
        float vertDistance = tile1.getNbVertDistance(neighbourIdx1);
        byte flags = (byte)(DGraphTile.NB_FLAG_VALID | DGraphTile.NB_FLAG_PRIMARY_DIRECTION);
        byte oppositeBorder = Border.oppositeBorder(border);

        int nextNeighbourIdx2 = tile2.getNdNeighbourIdx(nodeIdx2);
        tile2.addNeighbourAt(neighbourIdxTile2, nodeIdx1, nextNeighbourIdx2,(short)-1, oppositeBorder, flags, distance, -vertDistance);
        tile2.addNeighbour(nodeIdx2, (short)-1, (short)-1, border, flags, distance, vertDistance); // add reverse neighbour
        tile2.setNdNeighbourIdx(nodeIdx2,neighbourIdxTile2);
    }

}
