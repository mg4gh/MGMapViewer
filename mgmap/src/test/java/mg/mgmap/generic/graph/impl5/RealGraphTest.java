package mg.mgmap.generic.graph.impl5;

import org.junit.Assert;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;
import org.mapsforge.map.datastore.MapDataStore;
import org.mapsforge.map.reader.MapFile;

import java.io.File;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import mg.mgmap.activity.mgmap.ExtendedMapFile;
import mg.mgmap.activity.mgmap.MapViewerBase;
import mg.mgmap.activity.mgmap.MultiMapDataStore;
import mg.mgmap.activity.mgmap.features.routing.RoutingProfile;
import mg.mgmap.activity.mgmap.features.routing.profile.Hiking;
import mg.mgmap.activity.mgmap.features.routing.profile.TrekkingBike;
import mg.mgmap.application.util.ElevationProvider;
import mg.mgmap.application.util.ElevationProviderImplHelper2;
import mg.mgmap.application.util.HgtProvider2;
import mg.mgmap.application.util.PersistenceManager;
import mg.mgmap.application.util.WayProviderHelper;
import mg.mgmap.generic.graph.GraphAlgorithm;
import mg.mgmap.generic.model.MultiPointModel;
import mg.mgmap.generic.model.PointModel;
import mg.mgmap.generic.model.PointModelImpl;
import mg.mgmap.generic.model.PointModelUtil;
import mg.mgmap.generic.util.ObservableImpl;
import mg.mgmap.generic.util.Pref;
import mg.mgmap.generic.util.WayProvider;
import mg.mgmap.generic.util.basic.MGLog;

@FixMethodOrder(MethodSorters.DEFAULT)
public class RealGraphTest {
    RoutingProfile rp = new TrekkingBike();


    /** Multiple long distance routings - just check that a route is found */
    @Test
    public void test01_1() {
        MGLog.logConfig.put("mg.mgmap", MGLog.Level.WARN);
        MGLog.setUnittest(true);

        ElevationProviderImplHelper2 elevationProvider = new ElevationProviderImplHelper2( new HgtProvider2() );
        elevationProvider.getPrefBicubicInterpolation().setValue(true);
        elevationProvider.getPrefBicubicSplineInterpolation().setValue(true);
        File mapFile = new File("src/test/assets/map_local/Germany-South_oam.osm.map"); // !!! map is not uploaded to git (due to map size)
        System.out.println(mapFile.getAbsolutePath()+" "+mapFile.exists());

        MultiMapDataStore mmds = new MultiMapDataStore(MultiMapDataStore.DataPolicy.FAST_DETAILS);
        ExtendedMapFile mds = new ExtendedMapFile("MAPSFORGE: Germany-South_oam.osm.map", mapFile, "de");
        mmds.addMapDataStore(mds, false, false);
        WayProvider wayProvider = new WayProviderHelper(mmds);

        Pref<Boolean> prefWayDetails = new Pref<>(false);
        Pref<String> prefRoutingAlgorithm = new Pref<>("BidirectionalAstarExt");
        Pref<Boolean> prefSmooth4Routing = new Pref<>(true);
        Pref<String> prefSmoothDistance = new Pref<>("32");
        DGraphTileFactory graphTileFactory = new DGraphTileFactory().onCreate(null, wayProvider,elevationProvider,prefWayDetails,
                prefRoutingAlgorithm, prefSmooth4Routing, prefSmoothDistance, Config.ZOOM_LEVEL, 1000, MapViewerBase.TILE_SIZE);


        ArrayList<DGraphTile> tiles = new ArrayList<>();
        PointModel pm1 = new PointModelImpl(49.405761,8.679108); // Heidelberg
        PointModel pm2 = new PointModelImpl(49.792993,9.925837); // Würzburg


//        PointModel pm1 = new PointModelImpl(49.405618,8.679108); // Heidelberg
//        PointModel pm1 = new PointModelImpl(49.405673,8.679079); // Heidelberg
//        PointModel pm1 = new PointModelImpl(49.406391, 8.679864); // Heidelberg
//        PointModel pm2 = new PointModelImpl(49.792982, 9.925589); // Würzburg
//        PointModel pm2 = new PointModelImpl(49.792999, 9.925915); // Würzburg
//        PointModel pm2 = new PointModelImpl(49.921241, 10.178596); // Wipfeld (Main)
//        PointModel pm2 = new PointModelImpl(50.043004, 10.237682); // Schweifurt
//        PointModel pm2 = new PointModelImpl(50.355218, 10.687741); // Streufdorf

        double distance;
        {
            DApproach dpm1 = graphTileFactory.calcApproach(pm1, PointModelUtil.getCloseThreshold());
            assert (dpm1 != null);
            assert (dpm1.getApproachNode() != null);
            tiles.add(graphTileFactory.getGraphTile(dpm1));

            DApproach dpm2 = graphTileFactory.calcApproach(pm2, PointModelUtil.getCloseThreshold());
            assert (dpm2 != null);
            assert (dpm2.getApproachNode() != null);
            tiles.add(graphTileFactory.getGraphTile(dpm2));

            System.out.println("tiles="+tiles);
            System.out.println("Cache="+graphTileFactory.getCached());
            DGraphMulti graphMulti = new DGraphMulti(graphTileFactory, tiles);

            GraphAlgorithm algorithm = graphTileFactory.getAlgorithmForGraph(graphMulti, rp);
            algorithm.setRouteIntermediatesObservable(new ObservableImpl());
            MultiPointModel mpm1 = algorithm.perform(dpm1, dpm2, Double.MAX_VALUE, new AtomicInteger(), new ArrayList<>());
            System.out.println(algorithm.getResult());
            graphMulti.finalizeUsage();
            graphTileFactory.serviceCache();

            distance = PointModelUtil.distance(mpm1);
            System.out.printf(Locale.ENGLISH, "distance: %.1f%n", distance);
            assert (mpm1.size() > 2);
            if (algorithm instanceof BidirectionalAStar bas){
                assert (bas.rc == 0);
            }
            for (DGraphTile dGraphTile : tiles) dGraphTile.destroy();
        }
    }


    // repeat test with small in memory cache size
    @Test
    public void test03_3() {
        MGLog.logConfig.put("mg.mgmap", MGLog.Level.WARN);
        MGLog.setUnittest(true);

        ElevationProvider elevationProvider = new ElevationProviderImplHelper2( new HgtProvider2() );
        File mapFile = new File("src/test/assets/map_local/Germany-South_oam.osm.map"); // !!! map is not uploaded to git (due to map size)
        System.out.println(mapFile.getAbsolutePath()+" "+mapFile.exists());

        MapDataStore mds = new MapFile(mapFile, "de");
        WayProvider wayProvider = new WayProviderHelper(mds);

        Pref<Boolean> prefWayDetails = new Pref<>(false);
        Pref<String> prefRoutingAlgorithm = new Pref<>("BidirectionalAstarExt");
        Pref<Boolean> prefSmooth4Routing = new Pref<>(false);
        Pref<String> prefSmoothDistance = new Pref<>("16");
        DGraphTileFactory graphTileFactory = new DGraphTileFactory().onCreate(null, wayProvider,elevationProvider,prefWayDetails,
                prefRoutingAlgorithm, prefSmooth4Routing, prefSmoothDistance, Config.ZOOM_LEVEL, 2, MapViewerBase.TILE_SIZE);

        ArrayList<DGraphTile> tiles = new ArrayList<>();
        PointModel pm1 = new PointModelImpl(49.405761,8.679108); // Heidelberg
        PointModel pm2 = new PointModelImpl(49.792993,9.925837); // Würzburg

        double distance;
        {
            DApproach dpm1 = graphTileFactory.calcApproach(pm1, PointModelUtil.getCloseThreshold());
            assert (dpm1 != null);
            assert (dpm1.getApproachNode() != null);
            tiles.add(graphTileFactory.getGraphTile(dpm1));

            DApproach dpm2 = graphTileFactory.calcApproach(pm2, PointModelUtil.getCloseThreshold());
            assert (dpm2 != null);
            assert (dpm2.getApproachNode() != null);
            tiles.add(graphTileFactory.getGraphTile(dpm2));

            System.out.println("tiles="+tiles);
            System.out.println("Cache="+graphTileFactory.getCached());
            DGraphMulti graphMulti = new DGraphMulti(graphTileFactory, tiles);

            GraphAlgorithm algorithm = graphTileFactory.getAlgorithmForGraph(graphMulti, rp);
            MultiPointModel mpm1 = algorithm.perform(dpm1, dpm2, Double.MAX_VALUE, new AtomicInteger(), new ArrayList<>());
            System.out.println(algorithm.getResult());
            graphMulti.finalizeUsage();
            graphTileFactory.serviceCache();

//            System.out.println("ResultPath:");
//            for (int i=0; i<mpm1.size(); i++){
//                System.out.println(" i="+i+"  "+mpm1.get(i));
//            }
            distance = PointModelUtil.distance(mpm1);
            assert(mpm1.size() > 2);
            System.out.printf(Locale.ENGLISH, "distance: %.1f%n", distance);
        }
        System.out.printf(Locale.ENGLISH, "************************************* end 1  *****************************************************\n");
        for (DGraphTile dGraphTile : tiles) dGraphTile.destroy();
        tiles.clear();
        System.gc();

    }


    /**
     * Test for DTileConnector.connectFromTo:
     * Create route over two tiles, let these tiles put tu persistent cache, then delete one of them
     * On second use the deleted tile takes over neighbour relationships from still existing one. */
    @SuppressWarnings("ResultOfMethodCallIgnored")
    @Test
    public void test05_1() {
        MGLog.logConfig.put("mg.mgmap", MGLog.Level.DEBUG);
        MGLog.setUnittest(true);

        ElevationProviderImplHelper2 elevationProvider = new ElevationProviderImplHelper2( new HgtProvider2() );
        elevationProvider.getPrefBicubicInterpolation().setValue(true);
        elevationProvider.getPrefBicubicSplineInterpolation().setValue(true);
        File mapFile = new File("src/test/assets/map_local/Germany-South_oam.osm.map"); // !!! map is not uploaded to git (due to map size)
        System.out.println(mapFile.getAbsolutePath()+" "+mapFile.exists());

        MultiMapDataStore mmds = new MultiMapDataStore(MultiMapDataStore.DataPolicy.FAST_DETAILS);
//        MultiMapDataStore mmds = new MultiMapDataStore(MultiMapDataStore.DataPolicy.RETURN_ALL);
        ExtendedMapFile mds = new ExtendedMapFile("MAPSFORGE: Germany-South_oam.osm.map", mapFile, "de");
        mmds.addMapDataStore(mds, false, false);
        WayProvider wayProvider = new WayProviderHelper(mmds);

        Pref<Boolean> prefWayDetails = new Pref<>(false);
        Pref<String> prefRoutingAlgorithm = new Pref<>("BidirectionalAstarExt");
        Pref<Boolean> prefSmooth4Routing = new Pref<>(true);
        Pref<String> prefSmoothDistance = new Pref<>("32");
        File cacheDir = new File("cache_local");
        PersistenceManager.deleteRecursivly(cacheDir);
        cacheDir.mkdir();
        DGraphTileFactory graphTileFactory = new DGraphTileFactory().onCreate(cacheDir, wayProvider,elevationProvider,prefWayDetails,
                prefRoutingAlgorithm, prefSmooth4Routing, prefSmoothDistance, Config.ZOOM_LEVEL, 1000, MapViewerBase.TILE_SIZE);


        ArrayList<DGraphTile> tiles = new ArrayList<>();
        PointModel pm1 = new PointModelImpl(49.406173, 8.679068); // Heidelberg
        PointModel pm2 = new PointModelImpl(49.406381, 8.680313); // Heidelberg


        double distance1, distance2;
        {
            DApproach dpm1 = graphTileFactory.calcApproach(pm1, PointModelUtil.getCloseThreshold());
            assert (dpm1 != null);
            assert (dpm1.getApproachNode() != null);
            tiles.add(graphTileFactory.getGraphTile(dpm1));

            DApproach dpm2 = graphTileFactory.calcApproach(pm2, PointModelUtil.getCloseThreshold());
            assert (dpm2 != null);
            assert (dpm2.getApproachNode() != null);
            tiles.add(graphTileFactory.getGraphTile(dpm2));

            System.out.println("tiles="+tiles);
            System.out.println("Cache="+graphTileFactory.getCached());
            DGraphMulti graphMulti = new DGraphMulti(graphTileFactory, tiles);

            GraphAlgorithm algorithm = graphTileFactory.getAlgorithmForGraph(graphMulti, rp);
            algorithm.setRouteIntermediatesObservable(new ObservableImpl());
            MultiPointModel mpm1 = algorithm.perform(dpm1, dpm2, Double.MAX_VALUE, new AtomicInteger(), new ArrayList<>());
            System.out.println(algorithm.getResult());
            graphMulti.finalizeUsage();
            graphTileFactory.serviceCache();

            distance1 = PointModelUtil.distance(mpm1);
            System.out.printf(Locale.ENGLISH, "distance: %.1f%n", distance1);

            if (algorithm instanceof BidirectionalAStar bas){
                assert (bas.rc == 0);
            }
            for (DGraphTile dGraphTile : tiles) dGraphTile.destroy();

        }
        while (graphTileFactory.getCached().stream().anyMatch(t->t.graphModified)) {
            try {
                //noinspection BusyWait
                Thread.sleep(1000); // give lower prio thread of graphTileFactory.serviceCache time to persist tiles
            } catch (InterruptedException e) { System.out.println(e.getMessage()); }
        }
        graphTileFactory.tileCache.clear();
        File tile = new File(new File(cacheDir, "5598"),"8587");
        if (tile.exists()) {
            boolean res = tile.delete();
            System.out.println("delete "+tile+" returned "+res);
        }

        {
            DApproach dpm1 = graphTileFactory.calcApproach(pm1, PointModelUtil.getCloseThreshold());
            assert (dpm1 != null);
            assert (dpm1.getApproachNode() != null);
            tiles.add(graphTileFactory.getGraphTile(dpm1));

            DApproach dpm2 = graphTileFactory.calcApproach(pm2, PointModelUtil.getCloseThreshold());
            assert (dpm2 != null);
            assert (dpm2.getApproachNode() != null);
            tiles.add(graphTileFactory.getGraphTile(dpm2));

            System.out.println("tiles="+tiles);
            System.out.println("Cache="+graphTileFactory.getCached());
            DGraphMulti graphMulti = new DGraphMulti(graphTileFactory, tiles);

            GraphAlgorithm algorithm = graphTileFactory.getAlgorithmForGraph(graphMulti, rp);
            algorithm.setRouteIntermediatesObservable(new ObservableImpl());
            MultiPointModel mpm1 = algorithm.perform(dpm1, dpm2, Double.MAX_VALUE, new AtomicInteger(), new ArrayList<>());
            System.out.println(algorithm.getResult());
            graphMulti.finalizeUsage();
            graphTileFactory.serviceCache();

            distance2 = PointModelUtil.distance(mpm1);
            System.out.printf(Locale.ENGLISH, "distance: %.1f%n", distance2);

            if (algorithm instanceof BidirectionalAStar bas){
                assert (bas.rc == 0);
            }
            for (DGraphTile dGraphTile : tiles) dGraphTile.destroy();

        }
        Assert.assertEquals(distance1, distance2, 0.001);

    }

    /** Routing tests for specific cases */
    @Test
    public void test06_1() {
        MGLog.logConfig.put("mg.mgmap", MGLog.Level.WARN);
        MGLog.setUnittest(true);

        ElevationProviderImplHelper2 elevationProvider = new ElevationProviderImplHelper2( new HgtProvider2() );
        elevationProvider.getPrefBicubicInterpolation().setValue(true);
        elevationProvider.getPrefBicubicSplineInterpolation().setValue(true);
        File mapFile = new File("src/test/assets/map_local/Germany-South_oam.osm.map"); // !!! map is not uploaded to git (due to map size)
        System.out.println(mapFile.getAbsolutePath()+" "+mapFile.exists());

        MultiMapDataStore mmds = new MultiMapDataStore(MultiMapDataStore.DataPolicy.FAST_DETAILS);
        ExtendedMapFile mds = new ExtendedMapFile("MAPSFORGE: Germany-South_oam.osm.map", mapFile, "de");
        mmds.addMapDataStore(mds, false, false);
        WayProvider wayProvider = new WayProviderHelper(mmds);

        Pref<Boolean> prefWayDetails = new Pref<>(false);
        Pref<String> prefRoutingAlgorithm = new Pref<>("BidirectionalAstarExt");
        Pref<Boolean> prefSmooth4Routing = new Pref<>(true);
        Pref<String> prefSmoothDistance = new Pref<>("32");
        DGraphTileFactory graphTileFactory = new DGraphTileFactory().onCreate(null, wayProvider,elevationProvider,prefWayDetails,
                prefRoutingAlgorithm, prefSmooth4Routing, prefSmoothDistance, Config.ZOOM_LEVEL, 1000, MapViewerBase.TILE_SIZE);


        ArrayList<DGraphTile> tiles = new ArrayList<>();

        double distance;
        {
            // 1st Problem Hollmuth
            PointModel pm1 = new PointModelImpl(49.365779,8.794608);
            PointModel pm2 = new PointModelImpl(49.371844,8.795191);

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
            algorithm.setRouteIntermediatesObservable(new ObservableImpl());
            MultiPointModel mpm1 = algorithm.perform(dpm1, dpm2, Double.MAX_VALUE, new AtomicInteger(), new ArrayList<>());
            System.out.println(algorithm.getResult());
            graphMulti.finalizeUsage();
            graphTileFactory.serviceCache();

            distance = PointModelUtil.distance(mpm1);
            System.out.printf(Locale.ENGLISH, "distance: %.1f%n", distance);

            Assert.assertEquals(680.3, distance, 0.1);
            Assert.assertEquals(7, mpm1.size());
            if (algorithm instanceof BidirectionalAStar bas){
                assert (bas.rc == 0);
            }
            for (DGraphTile dGraphTile : tiles) dGraphTile.destroy();
        }
    }

    @Test
    public void test06_2() {
        MGLog.logConfig.put("mg.mgmap", MGLog.Level.WARN);
        MGLog.setUnittest(true);

        ElevationProviderImplHelper2 elevationProvider = new ElevationProviderImplHelper2( new HgtProvider2() );
        elevationProvider.getPrefBicubicInterpolation().setValue(true);
        elevationProvider.getPrefBicubicSplineInterpolation().setValue(true);
        File mapFile = new File("src/test/assets/map_local/Germany-South_oam.osm.map"); // !!! map is not uploaded to git (due to map size)
        System.out.println(mapFile.getAbsolutePath()+" "+mapFile.exists());

        MultiMapDataStore mmds = new MultiMapDataStore(MultiMapDataStore.DataPolicy.FAST_DETAILS);
        ExtendedMapFile mds = new ExtendedMapFile("MAPSFORGE: Germany-South_oam.osm.map", mapFile, "de");
        mmds.addMapDataStore(mds, false, false);
        WayProvider wayProvider = new WayProviderHelper(mmds);

        Pref<Boolean> prefWayDetails = new Pref<>(false);
        Pref<String> prefRoutingAlgorithm = new Pref<>("BidirectionalAstarExt");
        Pref<Boolean> prefSmooth4Routing = new Pref<>(true);
        Pref<String> prefSmoothDistance = new Pref<>("32");
        DGraphTileFactory graphTileFactory = new DGraphTileFactory().onCreate(null, wayProvider,elevationProvider,prefWayDetails,
                prefRoutingAlgorithm, prefSmooth4Routing, prefSmoothDistance, Config.ZOOM_LEVEL, 1000, MapViewerBase.TILE_SIZE);


        ArrayList<DGraphTile> tiles = new ArrayList<>();

        double distance;
        {
            // 2nd Problem Hollmuth
            PointModel pm1 = new PointModelImpl(49.365779,8.794608);
            PointModel pm2 = new PointModelImpl(49.371844,8.795191);

            DApproach dpm1 = graphTileFactory.calcApproach(pm1, PointModelUtil.getCloseThreshold());
            assert (dpm1 != null);
            assert (dpm1.getApproachNode() != null);
            tiles.add(graphTileFactory.getGraphTile(dpm1));

            DApproach dpm2 = graphTileFactory.calcApproach(pm2, PointModelUtil.getCloseThreshold());
            assert (dpm2 != null);
            assert (dpm2.getApproachNode() != null);
            tiles.add(graphTileFactory.getGraphTile(dpm2));

            DGraphMulti graphMulti = new DGraphMulti(graphTileFactory, tiles);

            GraphAlgorithm algorithm = graphTileFactory.getAlgorithmForGraph(graphMulti, new Hiking());
            algorithm.setRouteIntermediatesObservable(new ObservableImpl());
            MultiPointModel mpm1 = algorithm.perform(dpm1, dpm2, Double.MAX_VALUE, new AtomicInteger(), new ArrayList<>());
            System.out.println(algorithm.getResult());
            graphMulti.finalizeUsage();
            graphTileFactory.serviceCache();

            distance = PointModelUtil.distance(mpm1);
            System.out.printf(Locale.ENGLISH, "distance: %.1f%n", distance);

            Assert.assertEquals(680.3, distance, 0.1);
            Assert.assertEquals(7, mpm1.size());
            if (algorithm instanceof BidirectionalAStar bas){
                assert (bas.rc == 0);
            }
            for (DGraphTile dGraphTile : tiles) dGraphTile.destroy();
        }

        {
            // 2nd Problem Hollmuth
            PointModel pm1 = new PointModelImpl(49.367557,8.795180);
            PointModel pm2 = new PointModelImpl(49.370618,8.795214);

            DApproach dpm1 = graphTileFactory.calcApproach(pm1, PointModelUtil.getCloseThreshold());
            assert (dpm1 != null);
            assert (dpm1.getApproachNode() != null);
            DGraphTile tile1 = graphTileFactory.getGraphTile(dpm1);
            System.out.println(tile1.getNode(dpm1.node1Idx));
            System.out.println(dpm1.approachNode);
            System.out.println(tile1.getNode(dpm1.node2Idx));
            tiles.add(tile1);


            DApproach dpm2 = graphTileFactory.calcApproach(pm2, PointModelUtil.getCloseThreshold());
            assert (dpm2 != null);
            assert (dpm2.getApproachNode() != null);
            DGraphTile tile2 = graphTileFactory.getGraphTile(dpm2);
            System.out.println(tile2.getNode(dpm2.node1Idx));
            System.out.println(dpm2.approachNode);
            System.out.println(tile2.getNode(dpm2.node2Idx));
            tiles.add(tile2);

            DGraphMulti graphMulti = new DGraphMulti(graphTileFactory, tiles);

            GraphAlgorithm algorithm = graphTileFactory.getAlgorithmForGraph(graphMulti, new Hiking());
            algorithm.setRouteIntermediatesObservable(new ObservableImpl());
            MultiPointModel mpm1 = algorithm.perform(dpm1, dpm2, Double.MAX_VALUE, new AtomicInteger(), new ArrayList<>());
            System.out.println(algorithm.getResult());
            graphMulti.finalizeUsage();
            graphTileFactory.serviceCache();

            distance = PointModelUtil.distance(mpm1);
            System.out.printf(Locale.ENGLISH, "distance: %.1f%n", distance);
            for (int i=0; i<mpm1.size(); i++) System.out.println(mpm1.get(i));
            Assert.assertEquals(340.9, distance, 0.1);
            Assert.assertEquals(6, mpm1.size());

            if (algorithm instanceof BidirectionalAStar bas){
                assert (bas.rc == 0);
            }
            for (DGraphTile dGraphTile : tiles) dGraphTile.destroy();
        }
    }

    @Test
    public void test06_3() {
        MGLog.logConfig.put("mg.mgmap", MGLog.Level.WARN);
        MGLog.setUnittest(true);

        ElevationProviderImplHelper2 elevationProvider = new ElevationProviderImplHelper2( new HgtProvider2() );
        elevationProvider.getPrefBicubicInterpolation().setValue(true);
        elevationProvider.getPrefBicubicSplineInterpolation().setValue(true);
        File mapFile = new File("src/test/assets/map_local/Germany-South_oam.osm.map"); // !!! map is not uploaded to git (due to map size)
        System.out.println(mapFile.getAbsolutePath()+" "+mapFile.exists());

        MultiMapDataStore mmds = new MultiMapDataStore(MultiMapDataStore.DataPolicy.FAST_DETAILS);
        ExtendedMapFile mds = new ExtendedMapFile("MAPSFORGE: Germany-South_oam.osm.map", mapFile, "de");
        mmds.addMapDataStore(mds, false, false);
        WayProvider wayProvider = new WayProviderHelper(mmds);

        Pref<Boolean> prefWayDetails = new Pref<>(false);
        Pref<String> prefRoutingAlgorithm = new Pref<>("BidirectionalAstarExt");
        Pref<Boolean> prefSmooth4Routing = new Pref<>(true);
        Pref<String> prefSmoothDistance = new Pref<>("32");
        DGraphTileFactory graphTileFactory = new DGraphTileFactory().onCreate(null, wayProvider,elevationProvider,prefWayDetails,
                prefRoutingAlgorithm, prefSmooth4Routing, prefSmoothDistance, Config.ZOOM_LEVEL, 1000, MapViewerBase.TILE_SIZE);


        ArrayList<DGraphTile> tiles = new ArrayList<>();

        double distance;
        {
            // einfache Strecke Nahe Spyrer Hof
            PointModel pm1 = new PointModelImpl(49.396434,8.708706);
            PointModel pm2 = new PointModelImpl(49.397147,8.705246);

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
            algorithm.setRouteIntermediatesObservable(new ObservableImpl());
            MultiPointModel mpm1 = algorithm.perform(dpm1, dpm2, Double.MAX_VALUE, new AtomicInteger(), new ArrayList<>());
            System.out.println(algorithm.getResult());
            graphMulti.finalizeUsage();
            graphTileFactory.serviceCache();

            distance = PointModelUtil.distance(mpm1);
            System.out.printf(Locale.ENGLISH, "distance: %.1f%n", distance);

            Assert.assertEquals(476.7, distance, 0.1);
            Assert.assertEquals(52, mpm1.size());
            if (algorithm instanceof BidirectionalAStar bas){
                assert (bas.rc == 0);
            }
            for (DGraphTile dGraphTile : tiles) dGraphTile.destroy();
        }
    }

    @Test
    public void test06_4() {
        MGLog.logConfig.put("mg.mgmap", MGLog.Level.WARN);
        MGLog.setUnittest(true);

        ElevationProviderImplHelper2 elevationProvider = new ElevationProviderImplHelper2( new HgtProvider2() );
        elevationProvider.getPrefBicubicInterpolation().setValue(true);
        elevationProvider.getPrefBicubicSplineInterpolation().setValue(true);
        File mapFile = new File("src/test/assets/map_local/Germany-South_oam.osm.map"); // !!! map is not uploaded to git (due to map size)
        System.out.println(mapFile.getAbsolutePath()+" "+mapFile.exists());

        MultiMapDataStore mmds = new MultiMapDataStore(MultiMapDataStore.DataPolicy.FAST_DETAILS);
        ExtendedMapFile mds = new ExtendedMapFile("MAPSFORGE: Germany-South_oam.osm.map", mapFile, "de");
        mmds.addMapDataStore(mds, false, false);
        WayProvider wayProvider = new WayProviderHelper(mmds);

        Pref<Boolean> prefWayDetails = new Pref<>(false);
        Pref<String> prefRoutingAlgorithm = new Pref<>("BidirectionalAstarExt");
        Pref<Boolean> prefSmooth4Routing = new Pref<>(true);
        Pref<String> prefSmoothDistance = new Pref<>("32");
        DGraphTileFactory graphTileFactory = new DGraphTileFactory().onCreate(null, wayProvider,elevationProvider,prefWayDetails,
                prefRoutingAlgorithm, prefSmooth4Routing, prefSmoothDistance, Config.ZOOM_LEVEL, 1000, MapViewerBase.TILE_SIZE);


        ArrayList<DGraphTile> tiles = new ArrayList<>();

        double distance;
        {
            // Problemfall B45 Bammentaler Strasse
            PointModel pm1 = new PointModelImpl(49.382485,8.788726);
            PointModel pm2 = new PointModelImpl(49.361620,8.789067);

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
            algorithm.setRouteIntermediatesObservable(new ObservableImpl());
            MultiPointModel mpm1 = algorithm.perform(dpm1, dpm2, Double.MAX_VALUE, new AtomicInteger(), new ArrayList<>());
            System.out.println(algorithm.getResult());
            graphMulti.finalizeUsage();
            graphTileFactory.serviceCache();

            distance = PointModelUtil.distance(mpm1);
            System.out.printf(Locale.ENGLISH, "distance: %.1f%n", distance);

            Assert.assertEquals(2412.2, distance, 0.1);
            assert (mpm1.size() > 2);
            if (algorithm instanceof BidirectionalAStar bas){
                assert (bas.rc == 0);
            }
            for (DGraphTile dGraphTile : tiles) dGraphTile.destroy();
        }
    }

    @Test
    public void test06_5() {
        MGLog.logConfig.put("mg.mgmap", MGLog.Level.WARN);
        MGLog.setUnittest(true);

        ElevationProviderImplHelper2 elevationProvider = new ElevationProviderImplHelper2( new HgtProvider2() );
        elevationProvider.getPrefBicubicInterpolation().setValue(true);
        elevationProvider.getPrefBicubicSplineInterpolation().setValue(true);
        File mapFile = new File("src/test/assets/map_local/Germany-South_oam.osm.map"); // !!! map is not uploaded to git (due to map size)
        System.out.println(mapFile.getAbsolutePath()+" "+mapFile.exists());

        MultiMapDataStore mmds = new MultiMapDataStore(MultiMapDataStore.DataPolicy.FAST_DETAILS);
        ExtendedMapFile mds = new ExtendedMapFile("MAPSFORGE: Germany-South_oam.osm.map", mapFile, "de");
        mmds.addMapDataStore(mds, false, false);
        WayProvider wayProvider = new WayProviderHelper(mmds);

        Pref<Boolean> prefWayDetails = new Pref<>(false);
        Pref<String> prefRoutingAlgorithm = new Pref<>("BidirectionalAstarExt");
        Pref<Boolean> prefSmooth4Routing = new Pref<>(true);
        Pref<String> prefSmoothDistance = new Pref<>("32");
        DGraphTileFactory graphTileFactory = new DGraphTileFactory().onCreate(null, wayProvider,elevationProvider,prefWayDetails,
                prefRoutingAlgorithm, prefSmooth4Routing, prefSmoothDistance, Config.ZOOM_LEVEL, 1000, MapViewerBase.TILE_SIZE);


        ArrayList<DGraphTile> tiles = new ArrayList<>();

        double distance;
        {
            // Problemfall Heiligkreuzsteinach
            PointModel pm1 = new PointModelImpl(49.485806,8.791403);
            PointModel pm2 = new PointModelImpl(49.485658,8.789728);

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
            algorithm.setRouteIntermediatesObservable(new ObservableImpl());
            MultiPointModel mpm1 = algorithm.perform(dpm1, dpm2, Double.MAX_VALUE, new AtomicInteger(), new ArrayList<>());
            System.out.println(algorithm.getResult());
            graphMulti.finalizeUsage();
            graphTileFactory.serviceCache();

            distance = PointModelUtil.distance(mpm1);
            System.out.printf(Locale.ENGLISH, "distance: %.1f%n", distance);

            Assert.assertEquals(211.55, distance, 0.1);
            assert (mpm1.size() > 2);
            if (algorithm instanceof BidirectionalAStar bas){
                assert (bas.rc == 0);
            }
            for (DGraphTile dGraphTile : tiles) dGraphTile.destroy();
        }
    }

}
