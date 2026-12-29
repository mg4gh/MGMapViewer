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

import mg.mgmap.generic.graph.ApproachModel;
import mg.mgmap.generic.graph.Graph;
import mg.mgmap.generic.model.PointModel;
import mg.mgmap.generic.util.basic.MGLog;


/**
 * Realisation of a graph based on multiple tiles (GGraphTile) objects.
 * This graph is only used for one search with a BidirectionalAStar instance.
 */

public class DGraphMulti implements Graph {

    private static final MGLog mgLog = new MGLog(MethodHandles.lookup().lookupClass().getName());

    final DGraphTileFactory dGraphTileFactory;
    private int useCnt = 0;

    public DGraphMulti(DGraphTileFactory dGraphTileFactory, ArrayList<DGraphTile> gGraphTiles){
        this.dGraphTileFactory = dGraphTileFactory;
        for (DGraphTile dGraphTile : gGraphTiles){
            if (!dGraphTileFactory.tileCache.tileMap.containsKey(dGraphTile.tileIdx)){
                dGraphTileFactory.tileCache.put(dGraphTile.tile.tileX, dGraphTile.tile.tileY, dGraphTile);
            }
            use(dGraphTile);
        }
    }

    public int getTileCount(){
        return useCnt;
    }

    /** used for calculation of turningInstruction */
    @Override
    public ArrayList<PointModel> getNeighbours(PointModel pointModel, ArrayList<PointModel> neighbourPoints) {
        return getNeighbours(pointModel, neighbourPoints, true);
    }

    private ArrayList<PointModel> getNeighbours(PointModel pointModel, ArrayList<PointModel> neighbourPoints, boolean traverseBorder) {
        if (pointModel instanceof DNode dNode){
            DGraphTile dGraphTile = dGraphTileFactory.getDGraphTile(dNode.tileIdx);
            for (int neighbourIdx = dGraphTile.getNdNeighbourIdx(dNode.nodeIdx); neighbourIdx != -1; neighbourIdx = dGraphTile.getNbNextNeighbourIdx(neighbourIdx)){
                byte border = dGraphTile.getNbBorder(neighbourIdx);
                if (border == 0){
                    neighbourPoints.add(dGraphTile.getNode(dGraphTile.getNbNeighbourNodeIdx(neighbourIdx)));
                } else { // node is at the border
                    float distance = dGraphTile.getNbDistance(neighbourIdx);
                    DGraphTile neighbourGraphTile = dGraphTile.neighbourTiles[border];
                    DNode neighbourNode = neighbourGraphTile.getNode(dGraphTile.getNbNeighbourNodeIdx(neighbourIdx));
                    if (distance > 0){
                        neighbourPoints.add(neighbourNode);
                    } else { // (distance == 0) ==> neighbourPoint is identical
                        if (traverseBorder){
                            getNeighbours(neighbourNode, neighbourPoints, false);
                        }
                    }
                }
            }
        }
        return neighbourPoints;
    }


    // return true, if additional tile was loaded (not just from in memory cache)
    boolean preNodeRelax(int tileIdx, byte border){
        boolean changed = false;
        if (border != 0){ // add lazy expansion of GGraphMulti
            changed |= loadDGraphTileNeighbour(tileIdx, border, Border.BORDER_NODE_WEST);
            changed |= loadDGraphTileNeighbour(tileIdx, border, Border.BORDER_NODE_NORTH);
            changed |= loadDGraphTileNeighbour(tileIdx, border, Border.BORDER_NODE_EAST);
            changed |= loadDGraphTileNeighbour(tileIdx, border, Border.BORDER_NODE_SOUTH);
        }
        return changed;
    }

    // Returns true, if additional tile was loaded (not just from in memory cache)
    private boolean loadDGraphTileNeighbour(int tileIdx, byte nodeBorder, byte border){
        boolean bRes = false;
        if ( (nodeBorder & border) != 0 ) { // OK, this border is relevant for given node
            int tileX = DGraphTileFactory.getTileX(tileIdx);
            int tileY = DGraphTileFactory.getTileY(tileIdx);
            int tileXn = tileX + Border.deltaX(border);
            int tileYn = tileY + Border.deltaY(border);
            DGraphTile dGraphTileNeighbour = dGraphTileFactory.getDGraphTile(tileXn, tileYn, false);

            if (dGraphTileNeighbour == null){
                dGraphTileNeighbour = dGraphTileFactory.getDGraphTile(tileXn, tileYn, true);
                mgLog.d(String.format(Locale.ENGLISH, "tileX=%d tileY=%d border=%d tileXn=%d tileYn=%d use=%b",tileX,tileY,border,tileXn,tileYn,dGraphTileNeighbour.used));
                bRes = true;
            }
            use(dGraphTileNeighbour);
        }

        return bRes;
    }

    private void use(DGraphTile dGraphTile){
        if (!dGraphTile.used){
            dGraphTile.resetNodeRefs();
            dGraphTile.setUsed(true);
            useCnt++;
            mgLog.d("use tileX="+dGraphTile.tile.tileX+" tileY="+dGraphTile.tile.tileY+" size: "+useCnt);
        }
    }

    @Override
    public ArrayList<PointModel> segmentNodes(ApproachModel approachModel) {
        // This operation is only supported from DGraphTile Objects
        return null;
    }

    @Override
    public String getRefDetails(PointModel node) {
        // This operation is only supported from DGraphTile Objects
        return "";
    }

    public void finalizeUsage(){
        mgLog.d("finalizeUsage A cntUsed="+cntUsed());
        for (DGraphTile dGraphTile : dGraphTileFactory.getCached()){
            dGraphTile.setUsed(false);
        }
        useCnt = 0;
        mgLog.d("finalizeUsage E cntUsed="+cntUsed());
    }

    public int cntUsed(){
        return (int) dGraphTileFactory.getCached().stream().filter(f->f.used).count();
    }
}
