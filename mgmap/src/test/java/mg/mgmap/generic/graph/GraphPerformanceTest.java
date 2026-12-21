package mg.mgmap.generic.graph;

import org.junit.Assert;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.mapsforge.map.datastore.MapDataStore;

import java.io.File;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import mg.mgmap.activity.mgmap.ExtendedMapFile;
import mg.mgmap.activity.mgmap.MultiMapDataStore;
import mg.mgmap.activity.mgmap.features.routing.RoutingProfile;
import mg.mgmap.activity.mgmap.features.routing.profile.TrekkingBike;
import mg.mgmap.application.util.ElevationProvider;
import mg.mgmap.application.util.ElevationProviderImplHelper2;
import mg.mgmap.application.util.HgtProvider2;
import mg.mgmap.application.util.PersistenceManager;
import mg.mgmap.application.util.WayProviderHelper;
import mg.mgmap.generic.graph.impl2.GGraphMulti;
import mg.mgmap.generic.graph.impl2.GGraphTile;
import mg.mgmap.generic.graph.impl2.GGraphTileFactory;
import mg.mgmap.generic.graph.impl5.DApproach;
import mg.mgmap.generic.graph.impl5.DGraphMulti;
import mg.mgmap.generic.graph.impl5.DGraphTile;
import mg.mgmap.generic.graph.impl5.DGraphTileFactory;
import mg.mgmap.generic.model.MultiPointModel;
import mg.mgmap.generic.model.PointModel;
import mg.mgmap.generic.model.PointModelImpl;
import mg.mgmap.generic.model.PointModelUtil;
import mg.mgmap.generic.util.Pref;
import mg.mgmap.generic.util.WayProvider;
import mg.mgmap.generic.util.basic.MGLog;

@FixMethodOrder(MethodSorters.NAME_ASCENDING )
public class GraphPerformanceTest {
    RoutingProfile rp = new TrekkingBike(100);


    PointModel pm1 = new PointModelImpl(49.405673,8.679079);
//    PointModel pm2 = new PointModelImpl(49.406390, 8.679864);
//    PointModel pm2 = new PointModelImpl(49.406624, 8.683024);
//    PointModel pm2 = new PointModelImpl(49.386410,8.703825);
    PointModel pm2 = new PointModelImpl(49.136262, 8.914056);
//    PointModel pm2 = new PointModelImpl(49.792982, 9.925589);

    /**
     * Repeat same routing with different condition - usually there is a speedup by the VM itself
     */
    @Test
    public void test04__DGraphRoute() {
        MGLog.logConfig.put("mg.mgmap", MGLog.Level.WARN);
        MGLog.setUnittest(true);

        File cacheDir = new File("cache_local");
        PersistenceManager.deleteRecursivly(cacheDir);
        //noinspection ResultOfMethodCallIgnored
        cacheDir.mkdirs();
        System.out.println(cacheDir.getAbsolutePath());

        DGraphTileFactory factory = getFactoryDG(null);
        // no persistent cache, start from scratch
        runTestDG(factory);
        // no persistent cache, repeat from in memory cache
        runTestDG(factory);

        factory = getFactoryDG(cacheDir);
        // now with persistent, start from scratch
        runTestDG(factory);
        // now with persistent, repeat from in memory cache
        runTestDG(factory);

        factory = getFactoryDG(cacheDir);
        // again with persistent, start from persistent cache
        runTestDG(factory);
        // again with persistent, repeat from in memory cache
        runTestDG(factory);
    }


    private DGraphTileFactory getFactoryDG(File cacheDir){
        ElevationProvider elevationProvider = new ElevationProviderImplHelper2( new HgtProvider2() );
        File mapFile = new File("src/test/assets/map_local/Germany-South_oam.osm.map"); // !!! map is not uploaded to git (due to map size)

        MultiMapDataStore mmds = new MultiMapDataStore(MultiMapDataStore.DataPolicy.FAST_DETAILS);
        MapDataStore mds = new ExtendedMapFile("MAPSFORGE: Germany-South_oam.osm.map", mapFile, "de");
        mmds.addMapDataStore(mds, false, false);
        WayProvider wayProvider = new WayProviderHelper(mmds);

        Pref<Boolean> prefWayDetails = new Pref<>(false);
        Pref<String> prefRoutingAlgorithm = new Pref<>("BidirectionalAstarExt");
        Pref<Boolean> prefSmooth4Routing = new Pref<>(false);
        Pref<String> prefSmoothDistance = new Pref<>("16");
        return new DGraphTileFactory().onCreate(cacheDir, wayProvider,elevationProvider,prefWayDetails,
                prefRoutingAlgorithm, prefSmooth4Routing, prefSmoothDistance);
    }

    int cntRunTest01 = 1;
    private MultiPointModel runTestDG(DGraphTileFactory graphTileFactory){
        System.out.printf(Locale.ENGLISH, "************************************* Start RunTest01: %d ************************************************%n", cntRunTest01);

        ArrayList<DGraphTile> tiles = new ArrayList<>();

        DApproach dpm1 = graphTileFactory.calcApproach(pm1, PointModelUtil.getCloseThreshold());
        assert (dpm1 != null);
        assert (dpm1.getApproachNode() != null);
        tiles.add(graphTileFactory.getGraphTile(dpm1));

        DApproach dpm2 = graphTileFactory.calcApproach(pm2, PointModelUtil.getCloseThreshold());
        assert (dpm2 != null);
        assert (dpm2.getApproachNode() != null);
        tiles.add(graphTileFactory.getGraphTile(dpm2));

        DGraphMulti graphMulti = new DGraphMulti(graphTileFactory, tiles);

        GraphAlgorithm algorithm = graphTileFactory.getAlgorithmForGraph(graphMulti, rp);
        MultiPointModel mpm1 = algorithm.perform(dpm1, dpm2, Double.MAX_VALUE, new AtomicInteger(), new ArrayList<>());
        System.out.println(algorithm.getResult().substring(1));
        graphMulti.finalizeUsage();
        graphTileFactory.serviceCache();
//        for (DGraphTile dGraphTile : tiles) dGraphTile.destroy();
        System.out.printf(Locale.ENGLISH, "distance: %.1f%n", PointModelUtil.distance(mpm1));
        System.out.printf(Locale.ENGLISH, "************************************** End RunTest01: %d *************************************************%n", cntRunTest01++);
        return mpm1;
    }

    /** Run GGraph Test for comparison */
    @Test
    public void test02__GGraphRoute() {
        MGLog.logConfig.put("mg.mgmap", MGLog.Level.WARN);
        MGLog.setUnittest(true);

        GGraphTileFactory factory = getFactoryGG();
        runTestGG(factory);
        runTestGG(factory);
        for (RoutingSummary summary : RoutingSummary.routingSummaries) {
            System.out.printf(Locale.ENGLISH, "%s\n",summary);
        }
    }

    private MultiPointModel runTestGG(GGraphTileFactory graphTileFactory) {
        ArrayList<GGraphTile> tiles = new ArrayList<>();

        ApproachModel dpm1 = graphTileFactory.calcApproach(pm1, PointModelUtil.getCloseThreshold());
        assert (dpm1 != null);
        assert (dpm1.getApproachNode() != null);
        tiles.add(graphTileFactory.getGraphTile(dpm1));

        ApproachModel dpm2 = graphTileFactory.calcApproach(pm2, PointModelUtil.getCloseThreshold());
        assert (dpm2 != null);
        assert (dpm2.getApproachNode() != null);
        tiles.add(graphTileFactory.getGraphTile(dpm2));

        GGraphMulti graphMulti = new GGraphMulti(graphTileFactory, tiles);

        graphTileFactory.connectApproach2Graph(graphMulti, dpm1);
        graphTileFactory.connectApproach2Graph(graphMulti, dpm2);
        graphTileFactory.checkDirectConnectApproaches(graphMulti, dpm1, dpm2);

        GraphAlgorithm algorithm = graphTileFactory.getAlgorithmForGraph(graphMulti, rp);
        MultiPointModel mpm1 = algorithm.perform(dpm1, dpm2, Double.MAX_VALUE, new AtomicInteger(), new ArrayList<>());
        System.out.printf(Locale.ENGLISH, "distance: %.1f%n", PointModelUtil.distance(mpm1));

        graphMulti.finalizeUsage();
        graphTileFactory.serviceCache();
        graphTileFactory.disconnectApproach2Graph(graphMulti, dpm1);
        graphTileFactory.disconnectApproach2Graph(graphMulti, dpm2);
        return mpm1;
    }

    private GGraphTileFactory getFactoryGG(){
        ElevationProvider elevationProvider = new ElevationProviderImplHelper2( new HgtProvider2() );
        File mapFile = new File("src/test/assets/map_local/Germany-South_oam.osm.map"); // !!! map is not uploaded to git (due to map size)
        System.out.println(mapFile.getAbsolutePath()+" "+mapFile.exists());

        MapDataStore mds = new ExtendedMapFile("MAPSFORGE: Germany-South_oam.osm.map", mapFile, "de");
        WayProvider wayProvider = new WayProviderHelper(mds);

        Pref<Boolean> prefWayDetails = new Pref<>(false);
        Pref<String> prefRoutingAlgorithm = new Pref<>("BidirectionalAstarExt");
        Pref<Boolean> prefSmooth4Routing = new Pref<>(false);
        Pref<String> prefSmoothDistance = new Pref<>("16");
        return new GGraphTileFactory().onCreate(wayProvider,elevationProvider,prefWayDetails,
                prefRoutingAlgorithm, prefSmooth4Routing, prefSmoothDistance);
    }


    /** Comparison between GGraph and DGraph */
    @Test
    public void test10__compare() {
        MGLog.logConfig.put("mg.mgmap", MGLog.Level.WARN);
        MGLog.setUnittest(true);

        DGraphTileFactory dGraphTileFactory = getFactoryDG(null);
        MultiPointModel mpmDG = runTestDG(dGraphTileFactory);

        GGraphTileFactory gGraphTileFactory = getFactoryGG();
        MultiPointModel mpmGG = runTestGG(gGraphTileFactory);

        Assert.assertEquals(PointModelUtil.distance(mpmDG), PointModelUtil.distance(mpmGG), 1.0);
    }

}
