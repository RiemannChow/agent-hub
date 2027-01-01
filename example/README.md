# Standalone examples

This directory is reserved for future examples. The root Maven build and Docker image run independently of it.

Put each example in its own `example/<name>/` directory. Keep its sources, dependencies, sample data and run instructions together. A Java example can use its own Maven project. A client can call a running Agent Hub instance through its public API.

Run examples explicitly. Starting Agent Hub should never run a walkthrough, load its fixtures or require its dependencies. Keep automated tests and their fixtures under `src/test/`.
