# Rust Edition (work in progress)

This branch is building [Starling](https://github.com/starling-client/starling) into the launcher,
so players do not install a second app. Starling is an unofficial port of Minecraft: Java Edition
in Rust, forked from [Horizon](https://github.com/ludovic111/horizon). It is not an official
Minecraft product.

Build it in with `tools/starling/fetch.sh`, then `tools/starling/build.sh`, then Gradle with
`-PstarlingDir=<output directory>`. The changes made to Starling are listed in `stage.py`.

State: compiled in CI; never run on a phone.

## Licence conditions

Starling is under the PolyForm Shield License 1.0.0 with the Starling Additional Terms, and code
published before that change under MIT. Required Notice: Copyright The Starling contributors
(https://github.com/starling-client/starling).

A launcher that ships it has to meet section 3 of those terms, among other things:

- it costs nothing, with no ads or paid features;
- the parts that are Starling, or based on it, stay under Starling's terms, and the complete source
  of each released build is public;
- it says it is based on Starling and links to it;
- it does not use Starling's logo, or its sign-in, update, telemetry or signing services, unless
  Starling's published policy allows it.

Read the terms themselves before releasing a build.
