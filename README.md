# CC:LiftLink

 * CC:LiftLink by Tom
 * Copyright (c) 2026 Tom
 * Licensed under the Source-Available License v1.0 (see LICENSE.md)

Forge 1.20.1/NeoForge 1.21.1 mod which exposes Create elevator **redstone contacts** as a CC:Tweaked peripheral named `create_elevator`.

The main setup only needs one linked elevator contact to work. Create: SubElevators is supported as an optional dependency: sub-level cabins are tracked by their own cabin position instead of Create's contraption entity.

## Build
```bash
./gradlew build
```

Built jar ends up in:
```bash
build/libs/
```

## Peripheral methods
- `listFloors()`
- `callToFloor(name)`
- `callToY(y)` - also accepts a Y coordinate for secret floors, e.g. `callToY(-20)`
- `getState()`
- `getCabY()`
- `getSpeed()`
- `getOffset()`
- `getTargetY()`
- `isMoving()`
- `getNearestFloor()`
- `getRole()`
- `getDiagnostics()`

## License
Source-Available License v1.0, see [LICENSE.md](LICENSE.md). Releases published before 19 December 2026 remain under the Mozilla Public License 2.0.
