# AGENTS.md

## What

This is a **library**, not an installable Kestra plugin. It produces no plugin jar (no shadow jar,
no `@Plugin` classes, no plugin doc/icons/metadata), and it is not indexed by the Kestra plugin
registry (`generate-shadowjar: false`, `skip-indexing: true` in CI).

- Provides the resource contract under `io.kestra.plugin.cloudproviders.shared`, consumed by the resource
  `Fetch` tasks of `plugin-aws`, `plugin-gcp` and `plugin-azure`.
- Includes: `CloudResource`, `CloudProvider`, `ResourceFilterInterface`, `ResourceFilter`,
  `CloudResourceService`, `ResourceFetchOutput`.

## Why

- The three `Fetch` tasks must write the same record and filter the same way, so one downstream flow
  handles every cloud. One copy of that code keeps them from drifting.
- Kestra core is not changed for this feature, so the shared code lives in this artifact, built
  against the 1.3.x core and usable from 2.x.

## How

### What belongs in the lib

Only provider-agnostic code: the record, the filter rules and the Ion writer. No cloud SDK dependency.

### What does not belong here

- Provider API calls, pagination and mapping to `CloudResource`: they stay in each plugin.
- Rules to detect default or auto-created resources: each plugin passes them as a predicate.
- Terraform or other IaC IDs: the record keeps native provider IDs only.

### Contract changes

The Ion record is the contract read downstream. Adding, renaming or changing the meaning of a field
of `CloudResource` requires bumping `CloudResourceService.SCHEMA_VERSION`.

### Consumer obligations

- `CloudResourceService.write` emits the `records` counter: the consuming task declares it with `@Metric`.
- Pass the raw region: the record turns a blank region into `null`, so do not map global resources to `""`.
- Each `Scope` flux must be lazy and signal on the subscribing thread (paginate synchronously), so `maxResults` stops paging and the scope state needs no locking.

### Release order

Release this library before bumping the version pinned by the plugins. During development, consumers
resolve it from `mavenLocal()` after `./gradlew publishToMavenLocal`.

### Project Structure

```
plugin-cloud-providers-lib/
├── src/main/java/io/kestra/plugin/cloudproviders/shared/
│   ├── CloudProvider.java
│   ├── CloudResource.java
│   ├── CloudResourceService.java
│   ├── ResourceFetchOutput.java
│   ├── ResourceFilter.java
│   └── ResourceFilterInterface.java
├── build.gradle
└── README.md
```

## References

- https://kestra.io/docs/plugin-developer-guide
- https://kestra.io/docs/plugin-developer-guide/contribution-guidelines
