package mg.mgmap.generic.graph.impl5;

import androidx.annotation.NonNull;

import org.mapsforge.core.model.LatLong;
import org.mapsforge.core.model.Tile;

import java.lang.invoke.MethodHandles;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.TreeMap;

import mg.mgmap.application.util.ElevationProvider;
import mg.mgmap.application.util.NativeBuffer;
import mg.mgmap.generic.graph.ApproachModel;
import mg.mgmap.generic.graph.Graph;
import mg.mgmap.generic.graph.WayAttributs;
import mg.mgmap.generic.model.BBox;
import mg.mgmap.generic.model.MultiPointModel;
import mg.mgmap.generic.model.PointModel;
import mg.mgmap.generic.model.PointModelUtil;
import mg.mgmap.generic.model.TrackLogStatistic;
import mg.mgmap.generic.model.WriteablePointModel;
import mg.mgmap.generic.model.WriteablePointModelImpl;
import mg.mgmap.generic.util.basic.LaLo;
import mg.mgmap.generic.util.basic.MGLog;

public class DGraphTile implements Graph {

    private static final MGLog mgLog = new MGLog(MethodHandles.lookup().lookupClass().getName());

    /* ******************************************************************************************** */
    /* **************************************** Node stuff **************************************** */
    /* ******************************************************************************************** */

    static int NODE_SIZE = 20;

    static int ND_LA_OFFSET = 0;        // delta latitude to tile min latitude (in microdegree) (use short)
    static int ND_LO_OFFSET = 2;        // delta longitude to tile min latitude (in microdegree)
    static int ND_ELE_OFFSET = 4;       // elevation as float
    @SuppressWarnings("unused")
    static int ND_ELEACC_OFFSET = 8;    // elevation accuracy as short (in 1 / PointModelUtile.ELE_FACTOR)
    // contains a subtile index list for latitude and index list for longitude - each SUBTILE_STEPS long; describes a bounding box containing point and all its neighbour points
    // these subtile information speed up approach search dramatically
    static int ND_SUBTILE_OFFSET = 10;
    static int ND_BORDER_OFFSET = 12;   // border information of a point (as a byte)
    static int ND_FLAGS_OFFSET = 13;    // Flags for validity, smoothing (only used during setup), settled information, just one neighbour (easy exclude dead ends)
    static int ND_NEIGHBOUR_OFFSET = 14;// Index of first neighbour (stored as unsigned short)
    static int ND_FW_REF_OFFSET = 16;   // forward NodeRef - either an index to eRefs (which means to a DNodeRef) or (if the node is settled in fw direction) a neighbour index in this DGrapghTile object
    static int ND_RV_REF_OFFSET = 18;   // backward NodeRef - either an index to eRefs (which means to a DNodeRef) or (if the node is settled in bw direction) a neighbour index in this DGrapghTile object

    static byte ND_FLAG_VALID = 0x01;
    static byte ND_FLAG_FIX = 0x02;
    static byte ND_FLAG_VISITED = 0x04;
    static byte ND_FLAG_HEIGHT_RELEVANT = 0x08;
    static byte ND_FW_SETTLED = 0x10;
    static byte ND_RV_SETTLED = 0x20;
    static byte ND_ONE_NB = 0x40;

    static short SUBTILE_STEPS = 8;

    void addNode(short dLa, short dLo, float ele, float eleAcc, short subtile, byte flags, byte border, int neighbourIdx){
        nodesBuffer.putShort(dLa);
        nodesBuffer.putShort(dLo);
        nodesBuffer.putFloat(ele);
        nodesBuffer.putShort(floatEleAccToShort(eleAcc));
        nodesBuffer.putShort(subtile);
        nodesBuffer.put(border);
        nodesBuffer.put(flags);
        nodesBuffer.putShort((short)neighbourIdx);
        nodesBuffer.putInt(-1); // resets fw and rv nodeRef
    }

    String nodeToString(int nodeIdx){
        ByteBuffer nodesBuffer = (Thread.currentThread().getName().equals("routing"))?this.nodesBuffer:nodesBufferClone;
        nodesBuffer.position( nodeIdx * NODE_SIZE);
        return String.format(Locale.ENGLISH, "nodeIdx=%04d lat=%02.6f lon=%02.6f ele=%+05.2f eleAcc=%+05.1f subtile=%04X border=%02x flags=%02x neighbourIdx=%05d  ref=%04X revRef=%04X ",
                nodeIdx, LaLo.md2d(minLa+nodesBuffer.getShort()), LaLo.md2d(minLo+nodesBuffer.getShort()), nodesBuffer.getFloat(), shortEleAccToFloat(nodesBuffer.getShort()), nodesBuffer.getShort(), nodesBuffer.get(), nodesBuffer.get(),
                s2i(nodesBuffer.getShort()), s2i(nodesBuffer.getShort()), s2i(nodesBuffer.getShort()) );
    }

    DNode getNode(int nodeIdx){
        ByteBuffer nodesBuffer = (Thread.currentThread().getName().equals("routing"))?this.nodesBuffer:nodesBufferClone;
        nodesBuffer.position(NODE_SIZE * nodeIdx);
        return new DNode(tileIdx,nodeIdx,minLa+nodesBuffer.getShort(),minLo+nodesBuffer.getShort(),nodesBuffer.getFloat(),shortEleAccToFloat(nodesBuffer.getShort()),nodesBuffer.getShort());
    }
    void getNodeData(DNode node, int nodeIdx){
        ByteBuffer nodesBuffer = (Thread.currentThread().getName().equals("routing"))?this.nodesBuffer:nodesBufferClone;
        nodesBuffer.position(NODE_SIZE * nodeIdx);
        node.tileIdx = tileIdx;
        node.nodeIdx = nodeIdx;
        node.setLa(minLa+nodesBuffer.getShort());
        node.setLo(minLo+nodesBuffer.getShort());
        node.setEle(nodesBuffer.getFloat());
        node.setEleAcc(shortEleAccToFloat(nodesBuffer.getShort()));
        node.subtile = nodesBuffer.getShort();
    }

    short getNdDLa(int nodeIdx){
        return nodesBuffer.getShort(NODE_SIZE * nodeIdx + ND_LA_OFFSET);
    }
    double getNdLat(int nodeIdx){
        return LaLo.md2d(minLa + getNdDLa(nodeIdx));
    }
    short getNdDLo(int nodeIdx){
        return nodesBuffer.getShort(NODE_SIZE * nodeIdx + ND_LO_OFFSET);
    }
    double getNdLon(int nodeIdx){
        return LaLo.md2d(minLo + getNdDLo(nodeIdx));
    }
    float getNdEle(int nodeIdx){
        return nodesBuffer.getFloat(NODE_SIZE * nodeIdx + ND_ELE_OFFSET);
    }
    short getNdSubtiles(int nodeIdx){
        return nodesBuffer.getShort(NODE_SIZE * nodeIdx + ND_SUBTILE_OFFSET);
    }
    byte getNdFlags(int nodeIdx){
        return nodesBuffer.get(NODE_SIZE * nodeIdx + ND_FLAGS_OFFSET);
    }
    void setNdFlags(int nodeIdx, byte flags){
        nodesBuffer.put(NODE_SIZE * nodeIdx + ND_FLAGS_OFFSET, flags);
    }
    boolean isNdValid(int nodeIdx){
        return (nodesBuffer.get(NODE_SIZE * nodeIdx + ND_FLAGS_OFFSET) & ND_FLAG_VALID) == ND_FLAG_VALID;
    }
    boolean isNdSettled(int nodeIdx, boolean reverse){
        return (nodesBuffer.get(NODE_SIZE * nodeIdx + ND_FLAGS_OFFSET) & (reverse?ND_RV_SETTLED:ND_FW_SETTLED)) != 0;
    }
    boolean isNdSettledOrOneNb(int nodeIdx, boolean reverse){
        return (nodesBuffer.get(NODE_SIZE * nodeIdx + ND_FLAGS_OFFSET) & ((reverse?ND_RV_SETTLED:ND_FW_SETTLED) | ND_ONE_NB)) != 0;
    }
    void setNdSettled(int nodeIdx, boolean reverse){
        byte flags = getNdFlags(nodeIdx);
        flags |= reverse?ND_RV_SETTLED:ND_FW_SETTLED;
        setNdFlags(nodeIdx, flags);
    }
    @SuppressWarnings("lossy-conversions")
    void setNdUnsettled(int nodeIdx){ // reset means always to reset fw and rv direction
        byte flags = getNdFlags(nodeIdx);
        flags &= ~(ND_FW_SETTLED | ND_RV_SETTLED);
        setNdFlags(nodeIdx, flags);
    }
    byte getNdBorder(int nodeIdx){
        return nodesBuffer.get(NODE_SIZE * nodeIdx + ND_BORDER_OFFSET);
    }
    int getNdNeighbourIdx(int nodeIdx){
        return s2i(nodesBuffer.getShort(NODE_SIZE * nodeIdx + ND_NEIGHBOUR_OFFSET));
    }
    void setNdNeighbourIdx(int nodeIdx, int neighbourIdx){
        nodesBuffer.putShort(NODE_SIZE * nodeIdx + ND_NEIGHBOUR_OFFSET, (short)neighbourIdx);
    }
    void setNdResetNodeRefs(int nodeIdx){
        nodesBuffer.putInt(NODE_SIZE * nodeIdx + ND_FW_REF_OFFSET, -1); // resets fw and rv nodeRef
    }
    int getNdRef(int nodeIdx, boolean reverse){
        return s2i(nodesBuffer.getShort(NODE_SIZE *nodeIdx + (reverse?ND_RV_REF_OFFSET:ND_FW_REF_OFFSET)));
    }

    void setNdRef(int nodeIdx, boolean reverse, int refIdx){
        nodesBuffer.putShort(NODE_SIZE *nodeIdx + (reverse?ND_RV_REF_OFFSET:ND_FW_REF_OFFSET), (short)refIdx);
    }

    static short floatEleAccToShort(float eleAcc){
        if (eleAcc == PointModel.NO_ACC) return -1; // NO_ACC is coded here with -1
        eleAcc = Math.max(0, Math.min(Short.MAX_VALUE / PointModelUtil.ELE_FACTOR, eleAcc));
        return (short)(eleAcc * PointModelUtil.ELE_FACTOR);
    }
    static float shortEleAccToFloat(short eleAcc){
        return (eleAcc==-1)?PointModel.NO_ACC:eleAcc / PointModelUtil.ELE_FACTOR;
    }

    // interprets short as unsigned short and return this as int; special handling for -1 to expand it to int -1
    static int s2i(short s){
        return (s==(short)-1)?-1:s&0xffff;
    }



    /* ******************************************************************************************** */
    /* ************************************* Neighbour stuff ************************************** */
    /* ******************************************************************************************** */

    static int NEIGHBOUR_SIZE = 20;
    static int NEIGHBOURS_FOR_FIX_GRAPH = 4;        // Reserve additional space for neighbours during fix graph phase

    static int NB_NEIGHBOUR_NODE_OFFSET = 0;        // index of neighbour node (unsigned short)
    static int NB_NEXT_NEIGHBOUR_OFFSET = 2;        // index of next neighbour (unsigned short)
    static int NB_WAY_ATTRIBUTES_OFFSET = 4;        // index of way attributes (to wayAttributesList)
    static int NB_BORDER_OFFSET = 6;                // border information of this neighbour
    static int NB_FLAGS_OFFSET = 7;                 // flags for validity and primary direction
    static int NB_DISTANCE_OFFSET = 8;              // distance as a float
    static int NB_VERT_DISTANCE_OFFSET = 12;        // vertical distance as a float
    static int NB_COST_OFFSET = 16;                 // cost as a float (or -1, if not yet calculated)

    static byte NB_FLAG_VALID = 0x01;
    static byte NB_FLAG_PRIMARY_DIRECTION = 0x02;

    void addNeighbour(int neighbourNodeIdx, int nextNeighbourIdx, short wayAttributesIdx, byte border, byte flags, float distance, float vertDistance){
        neighboursBuffer.putShort((short)neighbourNodeIdx);
        neighboursBuffer.putShort((short)nextNeighbourIdx);
        neighboursBuffer.putShort(wayAttributesIdx);
        neighboursBuffer.put(border);
        neighboursBuffer.put(flags);
        neighboursBuffer.putFloat(distance);
        neighboursBuffer.putFloat(vertDistance);
        neighboursBuffer.putFloat(-1f);
    }

    String neighbourToString(int neighbourIdx){
        neighboursBuffer.position( neighbourIdx * NEIGHBOUR_SIZE);
        return String.format(Locale.ENGLISH, "neighbourIdx=%05d neighbourNodeIdx=%04d nextNeighbourIdx=%05d wayAttributesIdx=%03d border=%02x flags=%02x distance=%+09.5f  vertDistance=%+09.5f  cost=%+09.5f ",
                neighbourIdx, neighboursBuffer.getShort() & 0xffff, neighboursBuffer.getShort() & 0xffff, neighboursBuffer.getShort(),
                neighboursBuffer.get(), neighboursBuffer.get(), neighboursBuffer.getFloat(), neighboursBuffer.getFloat(), neighboursBuffer.getFloat());
    }


    @SuppressWarnings("SameParameterValue")
    void addNeighbourAt(int neighbourIdx, int neighbourNodeIdx, int nextNeighbourIdx, short wayAttributesIdx, byte border, byte flags, float distance, float vertDistance){
        neighboursBuffer.position(neighbourIdx * NEIGHBOUR_SIZE);
        addNeighbour(neighbourNodeIdx, nextNeighbourIdx, wayAttributesIdx, border, flags, distance, vertDistance);
    }

    int getNbNeighbourNodeIdx(int neighbourIdx){
        return s2i(neighboursBuffer.getShort(NEIGHBOUR_SIZE * neighbourIdx + NB_NEIGHBOUR_NODE_OFFSET));
    }
    int getNbNextNeighbourIdx(int neighbourIdx){
        return s2i(neighboursBuffer.getShort(NEIGHBOUR_SIZE * neighbourIdx + NB_NEXT_NEIGHBOUR_OFFSET));
    }
    int getNbReverseIdx(int neighbourIdx){
        return neighbourIdx ^ 0x01;
    }
    short getNbWayAttributesIdx(int neighbourIdx){
        return neighboursBuffer.getShort(NEIGHBOUR_SIZE * neighbourIdx + NB_WAY_ATTRIBUTES_OFFSET);
    }
    float getNbDistance(int neighbourIdx){
        return neighboursBuffer.getFloat(NEIGHBOUR_SIZE * neighbourIdx + NB_DISTANCE_OFFSET);
    }
    float getNbVertDistance(int neighbourIdx){
        return neighboursBuffer.getFloat(NEIGHBOUR_SIZE * neighbourIdx + NB_VERT_DISTANCE_OFFSET);
    }
    float getNbCost(int neighbourIdx){
        return neighboursBuffer.getFloat(NEIGHBOUR_SIZE * neighbourIdx + NB_COST_OFFSET);
    }
    @SuppressWarnings("SameParameterValue")
    void setNbCost(int neighbourIdx, float cost){
        neighboursBuffer.putFloat(NEIGHBOUR_SIZE * neighbourIdx + NB_COST_OFFSET, cost);
    }
    byte getNbBorder(int neighbourIdx){
        return neighboursBuffer.get(NEIGHBOUR_SIZE * neighbourIdx + NB_BORDER_OFFSET);
    }
    byte getNbFlags(int neighbourIdx){
        return neighboursBuffer.get(NEIGHBOUR_SIZE * neighbourIdx + NB_FLAGS_OFFSET);
    }
    boolean isNbValid(int neighbourIdx){
        return (neighboursBuffer.get(NEIGHBOUR_SIZE * neighbourIdx + NB_FLAGS_OFFSET) & NB_FLAG_VALID) == NB_FLAG_VALID;
    }
    boolean isNbPrimaryDirection(int neighbourIdx){
        return (neighboursBuffer.get(NEIGHBOUR_SIZE * neighbourIdx + NB_FLAGS_OFFSET) & NB_FLAG_PRIMARY_DIRECTION) == NB_FLAG_PRIMARY_DIRECTION;
    }

    /* ******************************************************************************************** */
    /* ************************************ DGraphTile stuff ************************************** */
    /* ******************************************************************************************** */

    public enum State { INITIAL, INIT_FROM_SCRATCH, INIT_FROM_PERSISTENT_CACHE, FILLED, REFILLED, DESTROYED}

    // these static arrays are used during DGraphTile setup. Since they are static, they can be reused for multiple tiles - on the other hand this requires to prevent parallel access.
    // This is given due to serialisation in DGraphTileFactory.getDGraphTile().
    static ExDNode[] eNodes = null;             // filled on demand
    static ExDNeighbour[] eNeighbours = null;   // filled on demand
    static int nextFreeERefIdx = 0;
    static DNodeRef[] eRefs = null;             // prefilled fully - used round-robin during BidirectionalAStar.performAlgo()

    static synchronized void initStatics(){
        if (eNodes == null) eNodes = new ExDNode[Config.MAX_NODE_CNT]; // nodes instances created on demand
        if (eNeighbours == null) eNeighbours = new ExDNeighbour[Config.MAX_NEIGHBOUR_CNT]; // neighbour instances created on demand
        if (eRefs == null){
            eRefs = new DNodeRef[Config.MAX_DNODEREF_CNT];
            for (int i = 0; i< Config.MAX_DNODEREF_CNT; i++) {
                eRefs[i] = new DNodeRef();
            }
        }
    }


    final Tile tile;
    final ElevationProvider elevationProvider;
    final AlgorithmStatistics statistics;
    final double smoothingDistance; // negative value means no smoothing

    final int tileIdx;
    final BBox bBox;
    final int minLa,minLo,maxLa,maxLo;
    final short stepLa, stepLo; // for subtile calculation

    private final ArrayList<MultiPointModel> rawWays = new ArrayList<>();
    final ArrayList<WayAttributs> wayAttributesList = new ArrayList<>();
    int initialNodeCnt; // number of nodes after setup from WayProvider
    int maxNodeCnt; // since approach nodes no loanger added to the graph, it is identical to initialNodeCnt
    ByteBuffer nodesBuffer; // mainly for use by routing thread (exceptionally during load from persistent cache also from other threads)
    ByteBuffer nodesBufferClone; // used from DGraphAlgorithm worker thread for bestPath calculation
    int initialNeighbourCnt; // number of neighbours after setup from WayProvider
    int maxNeighbourCnt; // initial neighbour number + neighbours for fix graph + neighbours for tile interconnect (estimated value)
    ByteBuffer neighboursBuffer; // mainly for use by routing thread (exceptionally during load from persistent cache also from other threads)
    ByteBuffer neighboursBufferClone;  // used from DGraphAlgorithm worker thread for bestPath calculation
    int borderNodeCnt = 0; // number of border nodes - used to estimate necessary interconnect neighbours and thus maxNeighbourCnt

    // TODO Make this map also static???
    TreeMap<ExDNode, ExDNode> initialNodeMap = new TreeMap<>(); // sorted map of nodes - used only during setup

    // References to neighbour tiles (set while tile is in in-memory cache)
    final DGraphTile[] neighbourTiles = new DGraphTile[Border.BORDER_NODE_WEST+1];//use BORDER constants as index, although some entries stay always null
    // flags that indicate which interconnect neighbours are already added
    byte neighbourConnected = 0; // if e.g. neighbours on BORDER_NODE_WEST are added, then this bit is set in neighbourConnected

    boolean graphModified = false; // will be set on initial load and on connect with a neighbour tile - used to know, if putting to persistent cache makes sense
    boolean used = false; // true, if it is part of a DGraphMulti
    State state = State.INITIAL;
    NativeBuffer naBuNodes = null; // base native buffer for nodeBuffer
    NativeBuffer naBuNeighbours = null; // base native buffer for neighbourBuffer

    private final WriteablePointModel clipRes = new WriteablePointModelImpl(); // pre allocated model for clip result
    long setupStartNanos;
    long accessTime = 0; // used for cache
    HashMap <Long, Short> waValueIndexMap = null; // HashMap  waValue -> Index in wayAttributesList
    short wayIdx = 0; // raw Idx of way in tile - different from wayAttributesIdx

    public DGraphTile(Tile tile, ElevationProvider elevationProvider, AlgorithmStatistics statistics, double smoothingDistance){
        this.elevationProvider = elevationProvider;
        this.tile = tile;
        this.statistics = statistics;
        this.smoothingDistance = smoothingDistance;

        tileIdx = DGraphTileFactory.getTileIdx(tile.tileX, tile.tileY);

        bBox = BBox.fromBoundingBox(this.tile.getBoundingBox());
        minLa = LaLo.d2md(bBox.minLatitude);
        minLo = LaLo.d2md(bBox.minLongitude);
        maxLa = LaLo.d2md(bBox.maxLatitude);
        maxLo = LaLo.d2md(bBox.maxLongitude);
        stepLa = (short)((maxLa - minLa)/SUBTILE_STEPS + 1);
        stepLo = (short)((maxLo - minLo)/SUBTILE_STEPS + 1);

        initialNodeCnt = 0;
        initialNeighbourCnt = 0;
        neighbourTiles[0] = this;

        mgLog.d("created: "+this);
    }

    public void setupStarted(){
        DGraphTile.initStatics();
        state = State.INIT_FROM_SCRATCH;
        this.setupStartNanos = System.nanoTime();
        waValueIndexMap = new HashMap<>();
    }

    public void addLatLongs(WayAttributs wayAttributes, LatLong[] latLongs) {
        long startAdd = System.nanoTime();
        Short wayAttributesIdx = waValueIndexMap.get(wayAttributes.getWaValue());
        if (wayAttributesIdx == null){
            wayAttributesIdx = (short)wayAttributesList.size();
            waValueIndexMap.put(wayAttributes.getWaValue(), wayAttributesIdx);
            wayAttributesList.add(wayAttributes);
        }

        for (int i=1; i<latLongs.length; i++){
            double lat1 = PointModelUtil.roundMD(latLongs[i-1].latitude);
            double lon1 = PointModelUtil.roundMD(latLongs[i-1].longitude);
            double lat2 = PointModelUtil.roundMD(latLongs[i].latitude);
            double lon2 = PointModelUtil.roundMD(latLongs[i].longitude);

            if ((lat1 == lat2) && (lon1 == lon2)) continue; // no segment, when start and end identically (happend at Hornisgrinde, Bismarckturm)

            bBox.clip(lat1, lon1, lat2, lon2, clipRes); // clipRes contains the clip result
            lat2 = clipRes.getLat();
            lon2 = clipRes.getLon();
            bBox.clip(lat2, lon2, lat1, lon1, clipRes); // clipRes contains the clip result
            lat1 = clipRes.getLat();
            lon1 = clipRes.getLon();
            if (bBox.contains(lat1, lon1) && bBox.contains(lat2, lon2)){
                ExDNode node1 = getAddNode( lat1, lon1);
                ExDNode node2 = getAddNode( lat2, lon2);
                addSegment(wayAttributesIdx, wayIdx, node1, node2);
            }
        }
        wayIdx++;
        statistics.addNanos += (System.nanoTime() - startAdd);
    }

    public void setupFinished(){
        waValueIndexMap = null;
        fixGraph();
        smooth(smoothingDistance);
        setSubtiles();

        maxNodeCnt = initialNodeCnt;
        naBuNodes = new NativeBuffer(this+" nodes filled", (long) maxNodeCnt * NODE_SIZE);
        nodesBuffer = naBuNodes.getBuffer();
        for (int i=0; i<initialNodeCnt; i++){
            ExDNode node = eNodes[i];
            byte flags = (byte)(node.flags & ND_FLAG_VALID);
            if ((node.neighbourCnt == 1) && (node.border == 0)) flags |= ND_ONE_NB;
            addNode(node.dla, node.dlo, node.getEle(), node.getEleAcc(), node.subtile, flags , node.border, node.neighbour==null?-1:node.neighbour.neighbourIdx);
            node.neighbour = null;
        }
        nodesBufferClone = nodesBuffer.duplicate();

        maxNeighbourCnt = initialNeighbourCnt+borderNodeCnt*3 + NEIGHBOURS_FOR_FIX_GRAPH; // one border node should have in avg not more than 1.5 neighbourNodes in the neighbour tile
        naBuNeighbours = new NativeBuffer(this+" neighbours filled", (long) maxNeighbourCnt * NEIGHBOUR_SIZE);
        neighboursBuffer = naBuNeighbours.getBuffer();
        for (int i=0; i<initialNeighbourCnt; i++) {
            ExDNeighbour neighbour = eNeighbours[i];
            addNeighbour(neighbour.neighbourNode.nodeIdx, neighbour.getNextNeighbourIdx(), neighbour.wayAttributesIdx, neighbour.border, neighbour.flags, neighbour.distance, neighbour.vertDistance);
            neighbour.neighbourNode = null;
            neighbour.nextNeighbour = null;
        }
        for (int i=initialNeighbourCnt; i<maxNeighbourCnt; i++) {
            addNeighbour(-1, -1, (short)-1, (byte)0, (byte)0, 0, 0);
        }
        neighboursBufferClone = neighboursBuffer.duplicate();

        initialNodeMap.clear();
        graphModified = true;
        state = State.FILLED;
        statistics.setupNanos += (System.nanoTime() - setupStartNanos);
    }

    /** Get ExDNode object for given latitude,longitude - either already existing one, or (if not yet existing) a new one */
    ExDNode getAddNode(double latitude, double longitude){
        int la = LaLo.d2md(latitude);
        int lo = LaLo.d2md(longitude);

        int expectedNodeIdx = initialNodeCnt;
        if (eNodes[expectedNodeIdx] == null) eNodes[expectedNodeIdx] = new ExDNode(expectedNodeIdx);
        ExDNode node = eNodes[expectedNodeIdx];
        node.init(la, lo, minLa, minLo);
        ExDNode mapNode = initialNodeMap.putIfAbsent(node,node);
        if (mapNode == null){ // node is not yet existing
            elevationProvider.setElevation(node);
            if (la == minLa) node.border|= Border.BORDER_NODE_SOUTH;
            if (lo == minLo) node.border|= Border.BORDER_NODE_WEST;
            if (la == maxLa) node.border|= Border.BORDER_NODE_NORTH;
            if (lo == maxLo) node.border|= Border.BORDER_NODE_EAST;
            if (node.border != 0) borderNodeCnt++;
            initialNodeCnt++;
            return node;
        } else {
            return mapNode;
        }
    }

    /** Used during init phase (mainly while addLatLongs + eventually during fix).
        This method is NOT used for the interconnect of tiles - this is done by the DTileConnector. */
    void addSegment(short wayAttributesIdx, short wayIdx, ExDNode node1, ExDNode node2){  //
        int expectedNeighbourIdx = initialNeighbourCnt;
        if (eNeighbours[expectedNeighbourIdx] == null) {
            eNeighbours[expectedNeighbourIdx] = new ExDNeighbour(expectedNeighbourIdx);
            eNeighbours[expectedNeighbourIdx+1] = new ExDNeighbour(expectedNeighbourIdx+1);
        }
        ExDNeighbour neighbour12 = eNeighbours[expectedNeighbourIdx];
        ExDNeighbour neighbour21 = eNeighbours[expectedNeighbourIdx+1];
        float distance = (float)PointModelUtil.distance(node1,node2);
        float vertDistance = PointModelUtil.verticalDistance(node1,node2);
        neighbour12.init(node2, node1.neighbour, neighbour21, wayAttributesIdx, wayIdx, distance, vertDistance, (byte)(NB_FLAG_VALID | NB_FLAG_PRIMARY_DIRECTION));
        neighbour21.init(node1, node2.neighbour, neighbour12, wayAttributesIdx, wayIdx, distance, -vertDistance, NB_FLAG_VALID);
        node1.neighbour = neighbour12;
        node2.neighbour = neighbour21;
        node1.neighbourCnt++;
        node2.neighbourCnt++;
        initialNeighbourCnt += 2;
    }

    /** calculation of subtile values for all nodes */
    void setSubtiles(){
        for (int idx=0; idx<initialNodeCnt; idx++){
            ExDNode node = eNodes[idx];
            if (node.hasFlags(ND_FLAG_VALID)){
                int minLaIdx = node.dla/stepLa;
                int maxLaIdx = minLaIdx;
                int minLoIdx = node.dlo/stepLo;
                int maxLoIdx = minLoIdx;
                for (ExDNeighbour neighbour = node.getNeighbour(); neighbour != null; neighbour = neighbour.nextNeighbour){
                    ExDNode neighbourNode = neighbour.neighbourNode;
                    int neighbourLaIdx = neighbourNode.dla/stepLa;
                    int neighbourLoIdx = neighbourNode.dlo/stepLo;
                    minLaIdx = Math.min(minLaIdx, neighbourLaIdx);
                    maxLaIdx = Math.max(maxLaIdx, neighbourLaIdx);
                    minLoIdx = Math.min(minLoIdx, neighbourLoIdx);
                    maxLoIdx = Math.max(maxLoIdx, neighbourLoIdx);
                }
                int laIdxs = 0, loIdxs = 0;
                for (int i=0; i<SUBTILE_STEPS; i++){
                    if ((minLaIdx <= i) && (i<=maxLaIdx)) laIdxs |= (1<<i);
                    if ((minLoIdx <= i) && (i<=maxLoIdx)) loIdxs |= (1<<i);
                }
                node.subtile = (short)((laIdxs << SUBTILE_STEPS) + loIdxs);
            } else {
                node.subtile = 0;
            }
        }
    }

    /** Without this fix graph procedure the routing will fail to find certain paths. So e.g., on the map it looks like a T-crossroad, but
     * in the data only two ends are connected and the third ends a few microdegrees beside. So usually these points can be combined to one point (default).
     * This makes sense, since a microdegree represents roughly 10cm, so e.g. if one way ends at one point and the other way ends 3 microdegrees way, then this
     * is roughly 30cm away, and you will be able to continue your path on the other way.<br/>
     * Exceptions are border points that may not be moved away, since tile interconnect will not work otherwise. If necessary, such border points can be interconnected. */
    void fixGraph(){
        if (initialNodeCnt == 0) return;
        long startNanos = System.nanoTime();
        int laThreshold = LaLo.d2md( PointModelUtil.latitudeDistance(Config.CONNECT_THRESHOLD_METER) );
        int loThreshold = LaLo.d2md( PointModelUtil.longitudeDistance(Config.CONNECT_THRESHOLD_METER, tile.getBoundingBox().getCenterPoint().getLatitude()) );

        ExDNode iNode = null;
        while ( (iNode = (iNode==null)?initialNodeMap.firstKey():initialNodeMap.higherKey(iNode)) != null){ // use the sorted map of nodes

            if (iNode.flags == 0) continue; // iNode is invalid, take next

            ExDNode nNode = iNode;
            while ( (nNode = initialNodeMap.higherKey(nNode)) != null){
                if (nNode.flags == 0) continue; // nNode is invalid, take next

                assert (nNode.dla >= iNode.dla);
                if ((nNode.dla-iNode.dla) > laThreshold) break; // due to the sorting further nodes wil have even a higher delta in the latitude
                if (Math.abs(nNode.dlo-iNode.dlo) > loThreshold) continue;
                if (PointModelUtil.distance(iNode, nNode) > Config.CONNECT_THRESHOLD_METER) continue;
                if (checkCommonWay(iNode, nNode)) continue; // points on the same way should not be connected

                if (nNode.border == 0){
                    reduceGraph(iNode, nNode); // drop nNode, replace neighbours with those from iNode
                } else if (iNode.border == 0){
                    reduceGraph(nNode, iNode); // drop iNode, replace neighbours with those from nNode
                    break; // abort nNode loop for given iNode, since iNode doesn't exist any more in the graph
                } else { // cannot drop both nodes (since they are border nodes)
                    // ==> just connect; accept potential problem with routing hints
                    addSegment((short)-1, (short)-1, iNode, nNode); // neighbours are in the potential tile connect area - this should be large enough
                }
            }
        }
        statistics.fixNanos += (System.nanoTime() - startNanos);
    }

    // reduce Graph by dropping nNode, all Neighbours form nNode will get iNode as a Neighbour
    private void reduceGraph(ExDNode iNode, ExDNode nNode){
        mgLog.v(()->"reduceGraph: "+nNode+"("+nNode.nodeIdx+") -> "+iNode+"("+iNode.nodeIdx+")");
        //determine last neighbour from iIdx
        ExDNeighbour lastNeighbour = iNode.neighbour; // assume that iNode has at least one neighbour (so is not null)
        while (lastNeighbour.nextNeighbour != null){
            lastNeighbour = lastNeighbour.nextNeighbour;
        }
        // now append all neighbours form nNode to iNode
        lastNeighbour.nextNeighbour = nNode.neighbour;
        // now iterate over all neighbours from nNode
        ExDNeighbour neighbour = nNode.neighbour;
        while (neighbour != null){
            // and set iNode as a Neighbour in the reverse neighbour
            neighbour.reverseNeighbour.neighbourNode = iNode;
            // fix also the distance entry for the neighbour and the reverse neighbour
            float distance = (float)PointModelUtil.distance(iNode, neighbour.neighbourNode);
            neighbour.distance = distance;
            neighbour.reverseNeighbour.distance = distance;
            float vertDistance = PointModelUtil.verticalDistance(iNode, neighbour.neighbourNode);
            neighbour.vertDistance = vertDistance;
            neighbour.reverseNeighbour.vertDistance = -vertDistance;
            // and move to next neighbour
            neighbour = neighbour.nextNeighbour;
            iNode.neighbourCnt++;
            nNode.neighbourCnt--;
        }
        // finally set nIdx to invalid
        nNode.flags = 0;
        if (nNode.neighbourCnt != 0) {
            mgLog.e("Inconsistency detected: "+this+" iNode="+iNode+" nNode="+nNode+" nNode.neighbourCnt="+nNode.neighbourCnt+" nNode.neighbour="+nNode.neighbour);
        }
        nNode.neighbour = null; // not necessary, but for defensive approach
    }

    boolean checkCommonWay(ExDNode node1, ExDNode node2){
        for (ExDNeighbour neighbour1 = node1.neighbour; neighbour1 != null; neighbour1 = neighbour1.nextNeighbour){
            for (ExDNeighbour neighbour2 = node2.neighbour; neighbour2 != null; neighbour2 = neighbour2.nextNeighbour){
                if (neighbour1.wayIdx == neighbour2.wayIdx) return true;
            }
        }
        return false;
    }

    int findFreeInterconnectNeighbour(){
        int neighbourIdx = initialNeighbourCnt; // all neighbours before are static
        while (isNbValid (neighbourIdx)){
            neighbourIdx += 2;
            assert (neighbourIdx < maxNeighbourCnt);
        }
        return neighbourIdx;
    }

    void resetNodeRefs(){
        for (int i=0; i<maxNodeCnt; i++){
            setNdResetNodeRefs(i);
            setNdUnsettled(i);
        }
    }

    void resetCosts(){
        for (int neighbourIdx = 0; neighbourIdx < maxNeighbourCnt; neighbourIdx++){
            setNbCost(neighbourIdx, -1); // reset cost - can be done even for invalid entries
        }
        for (int waIdx=0; waIdx<wayAttributesList.size(); waIdx++){
            wayAttributesList.get(waIdx).setDerivedData(null);
        }
    }

    @NonNull
    public String toString() {
        return "DGraphTile-("+tile.tileX+","+tile.tileY+") "+tileIdx;
    }

    /** Only used by FSGraphDetails - but there it is very useful */
    @Override
    public ArrayList<PointModel> segmentNodes(ApproachModel approachModel) {
        ArrayList<PointModel> resList = new ArrayList<>();
        if (approachModel instanceof DApproach dam) {
            assert (dam.tileIdx == tileIdx);
            resList.add(getNode(dam.node1Idx));
            resList.add(getNode(dam.node2Idx));
            int neighbourIdx =  getNbReverseIdx( dam.neighbour1to2 );
            int nodeIdx = dam.node2Idx;
            if (getNdBorder(nodeIdx) == 0){
                while ( (neighbourIdx = oppositeNeighbour(nodeIdx, neighbourIdx)) != -1){
                    nodeIdx = getNbNeighbourNodeIdx(neighbourIdx);
                    resList.add(getNode(nodeIdx));
                    if (getNdBorder(nodeIdx) != 0) break;
                    neighbourIdx = getNbReverseIdx(neighbourIdx);
                }
            }
            neighbourIdx = dam.neighbour1to2;
            nodeIdx = dam.node1Idx;
            if (getNdBorder(nodeIdx) == 0) {
                while ((neighbourIdx = oppositeNeighbour(nodeIdx, neighbourIdx)) != -1) {
                    nodeIdx = getNbNeighbourNodeIdx(neighbourIdx);
                    resList.add(0, getNode(nodeIdx));
                    if (getNdBorder(nodeIdx) != 0) break;
                    neighbourIdx = getNbReverseIdx(neighbourIdx);
                }
            }
        }
        return resList;
    }

    @Override
    public BBox getBBox(){
        return bBox;
    }

    // TODO This method should be dropped - nodeRefs are no longer available after end of routing, especially when tile is saved to persistent cache and for this purpose the nodeRefs are reset.
    @Override
    public String getRefDetails(PointModel node) {
        return "";
    }

    @Override
    public ArrayList<PointModel> getNeighbours(PointModel pointModel, ArrayList<PointModel> resList) { // this method is only supported by the DGraphMulti
        throw new UnsupportedOperationException();
    }

    /** Used during relaxing of border nodes to setup the nodeRef with its path back */
    int findNeighbourIdx(int nodeIdx, byte border, int neighbourNodeIdx) {
        int neighbourIdx = getNdNeighbourIdx(nodeIdx);
        while (neighbourIdx != -1) {
            if (getNbBorder(neighbourIdx) == border) {
                if (getNbNeighbourNodeIdx(neighbourIdx) == neighbourNodeIdx){
                    return neighbourIdx;
                }
            }
            neighbourIdx = getNbNextNeighbourIdx(neighbourIdx);
        }
        return -1;
    }

    /** Provide best approach as far as possible for this DGraphTile.
     * @param pos - given position to search approach for
     * @param bestApproach - best approach found so far
     * @param pmTempApproach - pre allocated Approach object for calculation (avoid generation of objects here)
     * @param closeThreshold - maximum distance for approach
     */
    void bestApproach(PointModel pos, DApproach bestApproach, WriteablePointModel pmTempApproach, int closeThreshold) {
        double closeDeltaLat = PointModelUtil.latitudeDistance(closeThreshold);
        double closeDeltaLon = PointModelUtil.longitudeDistance(closeThreshold, pos.getLat());
        int closeMaxLaIdx = Math.max( Math.min( (LaLo.d2md( pos.getLat() + closeDeltaLat ) - minLa) / stepLa, SUBTILE_STEPS -1), 0);
        int closeMinLaIdx = Math.max( Math.min( (LaLo.d2md( pos.getLat() - closeDeltaLat ) - minLa) / stepLa, SUBTILE_STEPS -1), 0);
        int closeMaxLoIdx = Math.max( Math.min( (LaLo.d2md( pos.getLon() + closeDeltaLon ) - minLo) / stepLo, SUBTILE_STEPS -1), 0);
        int closeMinLoIdx = Math.max( Math.min( (LaLo.d2md( pos.getLon() - closeDeltaLon ) - minLo) / stepLo, SUBTILE_STEPS -1), 0);

        int laIdxs = 0, loIdxs = 0;
        for (int idx = closeMinLaIdx; idx <= closeMaxLaIdx; idx++) laIdxs |= 1<<idx;
        for (int idx = closeMinLoIdx; idx <= closeMaxLoIdx; idx++) loIdxs |= 1<<idx;

        for (int nodeIdx = 0; nodeIdx < initialNodeCnt; nodeIdx++) {
            short subtile = getNdSubtiles(nodeIdx);
            int subtileLaIdxs = subtile >> 8;
            int subtileLoIdxs = subtile & 0xff;
            if ( ((subtileLaIdxs & laIdxs) == 0) || ((subtileLoIdxs & loIdxs) == 0) ) continue; // no overlap between point area (with its neighbours) and approach area (pos with close search area around)
             // don't need to check if node is valid, since subtile value for invalid nodes is 0
            int neighbourIdx = getNdNeighbourIdx(nodeIdx);
            double nodeLat = getNdLat(nodeIdx);
            double nodeLon = getNdLon(nodeIdx);
            float nodeEle = getNdEle(nodeIdx);
            while (neighbourIdx != -1) {
                if (((getNbFlags(neighbourIdx) & NB_FLAG_PRIMARY_DIRECTION) != 0) && (getNbBorder(neighbourIdx) == 0)) { // neighbour relations exist in both direction - here we can reduce to one; skip border neighbours
                    int neighbourNodeIdx = getNbNeighbourNodeIdx(neighbourIdx);
                    double neighbourNodeLat = getNdLat(neighbourNodeIdx);
                    double neighbourNodeLon = getNdLon(neighbourNodeIdx);
                    float neighbourNodeEle = getNdEle(neighbourNodeIdx);

                    if (PointModelUtil.findApproach(pos.getLat(), pos.getLon(),
                            nodeLat, nodeLon, nodeEle, 0L,
                            neighbourNodeLat, neighbourNodeLon, neighbourNodeEle, 0L,
                            pmTempApproach, closeThreshold)) {
                        float distance = (float) (PointModelUtil.distance(pos, pmTempApproach) + 0.0001);
                        if ((distance < closeThreshold) && (distance < bestApproach.getApproachDistance())) { // okay, is close ==> new Approach found; and it's better than current best
                            bestApproach.tileIdx = tileIdx;
                            bestApproach.node1Idx = nodeIdx;
                            bestApproach.node2Idx = neighbourNodeIdx;
                            bestApproach.neighbour1to2 = neighbourIdx;
                            bestApproach.pos = pos;
                            bestApproach.approachNode.tileIdx  = tileIdx;
                            bestApproach.approachNode.setLat(pmTempApproach.getLat());
                            bestApproach.approachNode.setLon(pmTempApproach.getLon());
                            bestApproach.approachNode.setEle(Math.round(pmTempApproach.getEle()*PointModelUtil.ELE_FACTOR)/PointModelUtil.ELE_FACTOR);
                            bestApproach.distance = distance;
                        }
                    }
                }
                neighbourIdx = getNbNextNeighbourIdx(neighbourIdx);
            }
        }
    }

    @SuppressWarnings("ConstantConditions")
    void setupStatistic(AlgorithmStatistics statistics){
        for (short nodeIdx=0; nodeIdx < maxNodeCnt; nodeIdx++){
            if (isNdValid(nodeIdx)){
                boolean isFwSettled = isNdSettled(nodeIdx, false);
                boolean isRvSettled = isNdSettled(nodeIdx, true);
                int fwRef = getNdRef(nodeIdx, false);
                int rvRef = getNdRef(nodeIdx, true);
                statistics.cntTotal++;
                if ((fwRef != -1) || (rvRef != -1)) {
                    statistics.cntRelaxed++;
                    if (isFwSettled || isRvSettled) {
                        statistics.cntSettled++;
                    }
                }
                if (!isFwSettled && (fwRef != -1)){
                    statistics.dNodeRefCnt++;
                }
                if (!isRvSettled && (rvRef < -1)){
                    statistics.dNodeRefCnt++;
                }
            }
        }
    }

    static int findFreeERefIdx(){
        int idx = nextFreeERefIdx;
        while (true){
            int nextIdx = (idx==Config.MAX_DNODEREF_CNT-1)?0:idx+1;
            if (nextIdx == nextFreeERefIdx) return -1;
            if (eRefs[idx].isValid()) {
                idx = nextIdx;
                continue;
            }
            nextFreeERefIdx = nextIdx;
            return idx;
        }
    }

    void smooth(double smoothingDistance){
        if (smoothingDistance <= 0) return;
        long startNanos = System.nanoTime();
        // Mark all nodes with != 2 Neighbours and all border nodes as FIX (and therefore HIGHT_RELEVANT)
        for (int nodeIdx=0; nodeIdx<initialNodeCnt; nodeIdx++){
            ExDNode node = eNodes[nodeIdx];
            if (node.hasFlags(NB_FLAG_VALID)){ // process only valid nodes
                node.setFlags(ND_FLAG_FIX, ND_FLAG_HEIGHT_RELEVANT);
                if (node.border == 0){
                    if ((node.neighbourCnt == 2) && (node.neighbour.wayAttributesIdx == node.neighbour.nextNeighbour.wayAttributesIdx)){
                        node.unsetFlags(ND_FLAG_FIX, ND_FLAG_HEIGHT_RELEVANT);
                    }
                }
            }
        }

        // Iterate over FIX nodes
        ArrayList<ExDNeighbour> smoothList = new ArrayList<>(); // contains neighbourIdx values that point to Nodes that are on the VISITING process
        for (ExDNode node = initialNodeMap.firstKey(); node != null; node = initialNodeMap.higherKey(node)){
            if (node.hasFlags(ND_FLAG_VALID, ND_FLAG_FIX)){ // node is valid and fix
                ExDNeighbour aNeighbour = null;
                while ( (aNeighbour = (aNeighbour==null)?node.neighbour:aNeighbour.nextNeighbour) != null){
                    ExDNeighbour neighbour = aNeighbour;

                    if (neighbour.neighbourNode.hasFlags(ND_FLAG_FIX ) || neighbour.neighbourNode.hasFlags(ND_FLAG_VISITED)){
                        continue; // VISITED -> path is already handled; FIX -> path cannot be smoothed
                    }
                    smoothList.clear();
                    smoothList.add(neighbour.reverseNeighbour); // a neighbour pointing to nodeIdx)

                    float minHeight = node.getEle();
                    float maxHeight = minHeight;
                    ExDNode lastHeightRelevantPoint = node;
                    float lastHeightRelevantPointEle = minHeight;
                    double distance2LastHeightRelevant = 0;

                    while (true) { // follow the neighbours until next FIX point - try to mark relevant points HEIGHT_RELEVANT; and all on the path as VISITED
                        if (neighbour == null){ // should never happen
                            mgLog.e("Inconsistency detected: node="+node+" aNeighbour="+aNeighbour);
                            break;
                        }
                        smoothList.add(neighbour);
                        ExDNode neighbourNode = neighbour.neighbourNode;
                        distance2LastHeightRelevant += neighbour.distance;

                        if (neighbourNode.hasFlags(ND_FLAG_FIX))
                            break; // new FIX point reached, no more intermediate HEIGHT_RELEVANT points (don't leave loop before adding this point to smoothList)
                        neighbourNode.setFlags(ND_FLAG_VISITED);

                        float neighbourNodeEle = neighbourNode.getEle();
                        minHeight = Math.min(minHeight, neighbourNodeEle);
                        maxHeight = Math.max(maxHeight, neighbourNodeEle);

                        if ((distance2LastHeightRelevant > smoothingDistance * 5) ||
                                ((Math.abs(neighbourNodeEle - lastHeightRelevantPointEle) >= TrackLogStatistic.ELE_THRESHOLD_ELSE) && (distance2LastHeightRelevant > smoothingDistance))) {
                            neighbourNode.setFlags(ND_FLAG_HEIGHT_RELEVANT);
                            lastHeightRelevantPoint = neighbourNode;
                            lastHeightRelevantPointEle = neighbourNodeEle;
                            minHeight = neighbourNodeEle;
                            maxHeight = neighbourNodeEle;
                            distance2LastHeightRelevant = 0;
                        }

                        neighbour = oppositeNeighbour(neighbourNode, neighbour.reverseNeighbour);
                    } // while (true)

                    if (!lastHeightRelevantPoint.hasFlags(ND_FLAG_FIX) && (distance2LastHeightRelevant < smoothingDistance)){
                        lastHeightRelevantPoint.unsetFlags(ND_FLAG_HEIGHT_RELEVANT);
                    }
                    // now height relevant points are marked

                    if (smoothList.size() <= 2) continue;

                    // now follow again the neighbours; sequence is in the smoothList given
                    int startIdx = 0;
                    while (startIdx < smoothList.size() -1) {
                        // first identify a subset of neighbours till next HEIGHT_RELEVANT point
                        int endIdx = startIdx + 1;
                        double totalDistance = 0;
                        while (true) {
                            ExDNode endNode = smoothList.get(endIdx).neighbourNode;
                            totalDistance += smoothList.get(endIdx).distance;
                            if (endNode.hasFlags(ND_FLAG_HEIGHT_RELEVANT))
                                break; // if endIdx is pointing to a node that is height relevant
                            endIdx++;
                        }
                        float startHeight = smoothList.get(startIdx).neighbourNode.getEle();
                        float endHeight = smoothList.get(endIdx).neighbourNode.getEle();

                        // now do the real smoothing for this segment of the smoothList
                        endIdx = startIdx + 1;
                        double distance = 0;
                        while (true) {
                            ExDNeighbour endNeighbour = smoothList.get(endIdx);
                            ExDNode endNode = endNeighbour.neighbourNode;
                            if (endNode.hasFlags(ND_FLAG_HEIGHT_RELEVANT)) {
                                validateVertDistance(endNeighbour);
                                break; // if endIdx is pointing to a node that is height relevant
                            }
                            distance += smoothList.get(endIdx).distance;
                            float height = (float) PointModelUtil.interpolate(0, totalDistance, startHeight, endHeight, distance);
                            height = Math.round(height * PointModelUtil.ELE_FACTOR) / PointModelUtil.ELE_FACTOR;
                            endNode.setEle(height);
                            validateVertDistance(endNeighbour);
                            endIdx++;
                        }
                        startIdx = endIdx;
                    }

                } // while (neighbourIdx != -1){ // ... and iterate over all its neighbours
            } // if node is valid and fix
        } // for (short nodeIdx=0; nodeIdx<initialNodeCnt; nodeIdx++){ // iterate over all nodes
        statistics.smoothNanos += (System.nanoTime() - startNanos);
    }

    void validateVertDistance(ExDNeighbour neighbour){
        ExDNode node1 = neighbour.reverseNeighbour.neighbourNode;
        ExDNode node2 = neighbour.neighbourNode;
        double vertDistance = PointModelUtil.verticalDistance(node1, node2);
        if (vertDistance != neighbour.vertDistance) {
            neighbour.vertDistance = (float) vertDistance;
            neighbour.reverseNeighbour.vertDistance = (float) -vertDistance;
        }
    }

    ExDNeighbour oppositeNeighbour(ExDNode node, ExDNeighbour givenNeighbour) {
        if (node.neighbourCnt != 2) return null;
        if (node.neighbour == givenNeighbour) return node.neighbour.nextNeighbour;
        if (node.neighbour.nextNeighbour == givenNeighbour) return node.neighbour;
        return null;
    }

    public int oppositeNeighbour(int nodeIdx, int givenNeighbourIdx){
        if (getNdBorder(nodeIdx) != 0) return -1; // segment always ends at border
        int firstNeighbour = getNdNeighbourIdx(nodeIdx);
        if (firstNeighbour == -1) return -1; // no neighbour
        int secondNeighbour = getNbNextNeighbourIdx(firstNeighbour);
        if (secondNeighbour == -1) return -1; // found just one neighbour
        int thirdNeighbour = getNbNextNeighbourIdx(secondNeighbour);
        if (thirdNeighbour != -1) return -1; // found third neighbour
        if (firstNeighbour == givenNeighbourIdx){
            return secondNeighbour;
        }
        if (secondNeighbour == givenNeighbourIdx){
            return firstNeighbour;
        }
        return -1; // should not happen (given neighbourNode is not neighbour to node
    }

    public ArrayList<MultiPointModel> getRawWays() {
        return rawWays;
    }

    synchronized void setUsed(boolean used){
        this.used = used;
    }

    /** Since during the setupFinished the native buffers for nodes and neighbours are allocated,
     * we need to free them at the end  of the usage of this object.
     */
    public void destroy(){
        if (!state.equals(State.DESTROYED)){
            state = State.DESTROYED;
            if (naBuNodes != null) {
                naBuNodes.free();
                naBuNodes = null;
            }
            if (naBuNeighbours != null) {
                naBuNeighbours.free();
                naBuNeighbours = null;
            }
        }
    }

}
