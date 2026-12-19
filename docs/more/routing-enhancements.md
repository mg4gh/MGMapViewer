# Routing enhancements - how the routing implementation evolved over the time

This page tries to describe the ideas from the original implementation of the routing feature and its improvements up to
the existing implementation.

### First approch

Following approach with java object and references was used for the first implementation: 

- use GNode 
  - latitude, longitude, elevation, elevation accuracy to describe Node, 
  - neighbour (to first GNeighbour), 
  - border, 
  - tileIdx (as a reference to owning tile)
  - nodeRef (to DNodeRef for related priority queue entries)
- GNeighbour
  - neighbourNode (to GNode)
  - nextNeighbour (to GNeighbour),
  - cost
  - wayAttributes
  - primaryDirection
  - border
- GNodeRef
  - node (to GNode)
  - neighbour (to GNeighbour)
  - predecessor (to GNode)
  - cost
  - heuristic
  - settled

A MultiGraph (consisting of multiple TileGraph objects - based on zoom level 15) was created prior to the real routing algorithm.
The prioQueue was set up during the routing process and contained an entry for each node that was settled or at least visited during neighbours settlement.
The first implementation did only provide the shortest path and a routing distance of 10km took significant time.

### Relevant improvements

Over the time there were a lot of attempts to improve this, some of them were withdrawn: 
- Introduction of Routing Profiles
  - Separate Routing profiles were created for ShortestPath, MTB1, MTB2, MTB3, TrekkingBike and later also for Hiking
- Bidirectional AStar
  - The bidirectional AStar starts at both ends, it needs in the Node additional an reverseNodeRef, in the neighbours a reference to the reverse neighbour and in the GNodeRef the reverse flag 
  - the search is basically split in two searchs each with roughly half of the depth. Due to the exponential growing effort this is a significant reduction.
  - Special treatment is necessary for the heuristic function and also for the end criteria, since the first match is not necessarily the best match.
- lazy load of tiles 
  - sometimes paths were not found, especially, if they were rather not straight from source to target
  - lazy load is extending the MultiGraph by a tile, when the routing algorithm hits the border of an alredy loaded tile and the neighbour tile is not yet loaded
  - no load of unused tiles
- memory supervision
  - when the routing algorithm with all its tiles, nodes, neighbours, nodeRefs exceeds the available memory, then the app is crashed.
  - with this improvement, the routing process aborted shorty before - this avoids at least the crash
  - it became clear that memory usage is the key factor for the ability of longer routes
- zoom level 14
  - An analysis of the mapsforge map dta showed that the subfiles with the most details hav a "native" zoom level of 14. So the most efficient way to access them is to use this zoom level.
- Attempt to organise nodes in a ByteBuffer that, where each entry is extended with metadata for a Red-Black-Tree. This sorted access is needed during graph setup to be  
  able to find out, if a node already exists. Unfortunately this approach was too slow
- Another attempt to organize each attribut in an array, each access for a node used the same index. Again, this was no performant.
- Introduction of intermediate nodes in a neighbour: After setup of the graph (including fix and smoothing) another step checked for nodes with two neighbours.
  From the routing point these nodes are not interesting. So a chain of neighbour relationships where the middle node have two neighbours are taken together
  to one neighbour and the intermediate nodes are store as a simple array with only latitude, longitude and elevation. This reduces the number of node and 
  neighbour objects. Less objects means less memory, means higher routing rage. And although this graph setup takes a little bit more time, the routing is simplified
  and the overall process become a bit faster. The disadvantage of this method is, that software structure for routing, but also for handling of source and target approach become
  much more complex.
- Remove node and predecessor references from GNodeRef so save memory.
- Again, to overcome the heap memory limit a direct ByteBuffer should help (allocated memory is separate from heap). To have still a fast setup, during the graph setup still pojos are used.
  This helps during setup (including fix and smooth). But at the end of the setup the content of these pojos is streamed to a direct ByteBuffer (one of nodes and one for neighbours).
  - the pojos can be reused for the next tile
  - the neighbours array contains some free space to add later neighbours to the neighbour tiles.
  - the approach of intermediate nodes is not used here, since it complicates the data structure (which would be a problem for the neighbourBuffer)
  - Source and target approach are no longer connected to the graph. Instead, start entries in the prioQueue for the node1 and node2 of source and target approach are created.
  - Unfortunately the overall effect of this complex change is rather low. The setup is a bit slower, the routing itself also. The memory usage is better, so the maximum distance with 
    TrekkingBike routing profile is now about 150km instead 100km.
- Replace the NodeRef Object in settled nodes with a link to the neighbour to identify the backward path. Most information in NodeRef object (like e.g. double values of heuristic and cost) are only 
  needed until the node is settled. So the number for nodeRef objects can be reduced from millions to thousands. 
- Use also direct ByteBuffer for Hgt data. Each loaded Hgt file consumes roughly 25MB. Since the cache contains up to 4 hgt file, this can sum up to 100MB. For long distances this
  limit to 4 files cause still a bottleneck in performance. Unfortunately, no gain in distance. This is because Android (other than standard Java) use also heap memory also for direct ByteBuffer.
- Use JNI to allocate memory for direct ByteBuffer. There is also in Android a way to use off heap memory. Use JNI and malloc to allocate the memory. It is possible to access this memory from 
  Java code as a direct ByteBuffer. Suddenly the (heap) memory consumption for nodes, neighbours and also for the hgt is no problem any more. Additionally, the caching algorithm for the hgt files 
  is changed.
- Size of in memory cache is increased drastically. 
- Use persistent cache to store the graph of a tile. Prior to storage are nodeRef information from the nodes and cost information from the neighbours reset.
  Loading a tile from the persistent cache is much faster than setup from scratch.
- Speedup routing algorithm with the idea of intermediate nodes. So if the relax process finds an intermediate node, it relaxes this way further to the next none-intermediate node. This is like a 
  turbo mechanism for relaxing these intermediate nodes. Special treatment is necessary, since the start entries in the prioQueue might be intermediate nodes. So, giving these entries a low heuristic value
  they are relaxed first to the next none-intermediate nodes.

