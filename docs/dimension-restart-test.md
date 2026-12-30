# Dynamic dimension restart regression

Run on a disposable dedicated server with a new world, IPC and its required dependencies. Keep the same world and mods for all three sessions. Use the server console. Wait for the server to finish starting each time.

For the concurrent generation regression, set the following properties before the first launch. This seed exposed a race in the shared structure palette on Forge 26.1.2. Issue the load commands together so the source and clone can generate in parallel. Check the logs for worker exceptions during chunk generation.

```properties
level-seed=-3167192130014914451
level-type=minecraft:flat
generator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:stone","height":3}]}
```

## Create the test world once

```mcfunction
dims add_dimension "check:empty" void
dims clone_dimension minecraft:overworld "check:copy"
dims add_dimension "check:discard" void
execute in check:empty run forceload add 0 0
execute in check:copy run forceload add 0 0
execute in minecraft:overworld run forceload add 0 0
```

## Check the new worlds before restarting

Wait for the chunks to load. Test both the void world and the clone before stopping the server. A world can appear in the registry and accept edits while missing from the server tick loop. This check catches that case.

```mcfunction
execute in check:empty run setblock 4 64 4 minecraft:stone
execute in check:copy run setblock 4 64 4 minecraft:stone
execute in check:empty run summon minecraft:item 4.5 70 4.5 {Tags:["empty_tick"],Item:{id:"minecraft:stick",count:1}}
execute in check:copy run summon minecraft:item 4.5 70 4.5 {Tags:["copy_tick"],Item:{id:"minecraft:stick",count:1}}
```

Wait two seconds. Both sticks must have fallen onto the stone. Look for both confirmations.

```mcfunction
execute in check:empty positioned 4.5 65 4.5 if entity @e[tag=empty_tick,distance=..1] run say EMPTY_TICKED
execute in check:copy positioned 4.5 65 4.5 if entity @e[tag=copy_tick,distance=..1] run say COPY_TICKED
```

## Set up the two entrances

Create two marker blocks and two named portals.

```mcfunction
execute in check:empty run setblock 1 64 1 minecraft:emerald_block
execute in check:copy run setblock 1 64 1 minecraft:diamond_block
execute in minecraft:overworld run summon minecraft:marker 2.5 66 2.5 {Tags:["src_copy"]}
execute in check:copy run summon minecraft:marker 2.5 66 2.5 {Tags:["dst_copy"]}
portal cb_make_portal 2 3 @e[tag=src_copy,limit=1] @e[tag=dst_copy,limit=1] gate_copy
execute in minecraft:overworld run summon minecraft:marker 9.5 66 2.5 {Tags:["src_empty"]}
execute in check:empty run summon minecraft:marker 9.5 66 2.5 {Tags:["dst_empty"]}
portal cb_make_portal 2 3 @e[tag=src_empty,limit=1] @e[tag=dst_empty,limit=1] gate_empty
```

## Add a global portal and a mounted mob

Before the first stop, add a ceiling connection and turn `gate_empty` into a horizontal 2× portal. These commands use the same disposable flat world. Wait for the pig to land on the platform before freezing its movement.

```mcfunction
portal global connect_ceil minecraft:overworld check:empty
execute in minecraft:overworld run data merge entity @e[name=gate_empty,limit=1] {axisWX:0.0d,axisWY:0.0d,axisWZ:1.0d,axisHX:1.0d,axisHY:0.0d,axisHZ:0.0d,scale:2.0d,teleportChangesScale:1b}
execute in check:empty run fill 7 53 0 12 53 6 minecraft:stone
execute in minecraft:overworld run summon minecraft:pig 9.5 69 2.5 {Invulnerable:1b,PersistenceRequired:1b,Tags:["scaled"],Passengers:[{id:"minecraft:chicken",Invulnerable:1b,NoAI:1b,PersistenceRequired:1b,Tags:["rider"]}]}
```

Run this once after landing.

```mcfunction
execute in check:empty positioned 9 54 2 run data merge entity @e[tag=scaled,distance=..14,limit=1] {NoAI:1b}
```

## Check all three sessions

Run these checks after creation and again after each full restart. Allow the forced chunks to load and tick before querying the entities. Never recreate the dimensions or portals on restart.

```mcfunction
execute in check:empty if block 1 64 1 minecraft:emerald_block run say EMPTY_VERIFIED
execute in check:copy if block 1 64 1 minecraft:diamond_block run say COPY_VERIFIED
execute in check:discard run say DISCARD_PRESENT
execute in minecraft:overworld run data get entity @e[name=gate_copy,limit=1] dimensionTo
execute in minecraft:overworld run data get entity @e[name=gate_copy,limit=1] UUID
execute in minecraft:overworld run data get entity @e[name=gate_empty,limit=1] dimensionTo
execute in minecraft:overworld run data get entity @e[name=gate_empty,limit=1] UUID
```

Expect both block confirmations, the destinations `check:copy` and `check:empty` and two distinct UUIDs. Record the UUIDs and confirm each stays identical across both restarts.

Check the mounted pair in all three sessions. Expect `RIDER_ATTACHED_OK`, a rider scale of 2 and the first column of values below.

```mcfunction
execute in check:empty positioned 9 54 2 as @e[tag=scaled,distance=..14] on passengers if entity @s[tag=rider] run say RIDER_ATTACHED_OK
attribute @e[tag=rider,limit=1] minecraft:scale get
attribute @e[tag=scaled,limit=1] minecraft:scale get
attribute @e[tag=scaled,limit=1] minecraft:movement_speed get
attribute @e[tag=scaled,limit=1] minecraft:jump_strength get
attribute @e[tag=scaled,limit=1] minecraft:step_height get
attribute @e[tag=scaled,limit=1] minecraft:safe_fall_distance get
attribute @e[tag=scaled,limit=1] minecraft:fall_damage_multiplier get
```

| Pig attribute | After 2× and both restarts | After inverse crossing |
| --- | ---: | ---: |
| Scale | 2 | 1 |
| Movement speed | 0.5 | 0.25 |
| Jump strength | ≈0.594 | ≈0.42 |
| Step height | 1.2 | 0.6 |
| Safe fall distance | 6 | 3 |
| Fall damage multiplier | 0.5 | 1 |

Test the ceiling on every start. Use fresh tags `ceiling0`, `ceiling1` and `ceiling2` for successive sessions. Wait about 1.5 seconds between the summon and the check. The result must include `GLOBAL_TRAVEL_OK`.

```mcfunction
execute in minecraft:overworld run summon minecraft:item 6.5 318.75 5.5 {Motion:[0.0d,0.30d,0.0d],NoGravity:1b,Tags:["ceiling0"],Item:{id:"minecraft:stick",count:1}}
execute in check:empty positioned 6.5 -64 5.5 if entity @e[tag=ceiling0,distance=..12] run say GLOBAL_TRAVEL_OK
```

1. After the initial checks, run `stop` without saving manually. Wait for exit and start the server again.
2. After the first restart, rerun the checks and verify travel below. Run `dims remove_dimension check:discard`, wait for the removal to complete, then run `save-all flush` and `stop`.
3. Start the server again and repeat the checks and travel. Only this time, the discard probe must report an unknown dimension. Both retained portals must still have their original UUIDs and destinations.

## Verify travel after each restart

Use a fresh tag on each run. Change `cross1` to `cross2` in both commands for the second restart.

```mcfunction
execute in minecraft:overworld run summon minecraft:item 2.5 66 1.25 {Motion:[0.0d,0.0d,0.30d],NoGravity:1b,Tags:["cross1"],Item:{id:"minecraft:stick",count:1}}
```

Wait about one second. The following command must print `TRAVEL_VERIFIED`. The distance filter limits the search to the destination dimension.

```mcfunction
execute in check:copy positioned 2.5 66 2.5 if entity @e[tag=cross1,distance=..12] run say TRAVEL_VERIFIED
```

## Verify the inverse crossing after the second restart

Create a 0.5× portal under the mounted pair and remove the platform.

```mcfunction
execute in check:empty run summon minecraft:marker 9.5 51 2.5 {Tags:["shrink_src"]}
execute in minecraft:overworld run summon minecraft:marker 11.5 66 10.5 {Tags:["shrink_dst"]}
portal cb_make_portal 5 5 @e[tag=shrink_src,limit=1] @e[tag=shrink_dst,limit=1] shrink_gate
execute in check:empty run data merge entity @e[name=shrink_gate,limit=1] {axisWX:0.0d,axisWY:0.0d,axisWZ:1.0d,axisHX:1.0d,axisHY:0.0d,axisHZ:0.0d,scale:0.5d,teleportChangesScale:1b}
execute in minecraft:overworld run fill 7 54 7 15 54 15 minecraft:stone
execute in check:empty run data merge entity @e[tag=scaled,limit=1] {NoAI:0b}
execute in check:empty run fill 7 53 0 12 53 6 minecraft:air
```

After landing, check the pair in the Overworld. Expect `RETURN_RIDER_OK` and a rider scale of 1. Repeat the pig attribute commands and compare with the last column above.

```mcfunction
execute in minecraft:overworld positioned 11 55 10 as @e[tag=scaled,distance=..12] on passengers if entity @s[tag=rider] run say RETURN_RIDER_OK
attribute @e[tag=rider,limit=1] minecraft:scale get
```
