# Using the API

The API isn't on a public Maven repository. Clone this repository and run:

```
./gradlew :api:publishToMavenLocal
```

**Gradle**

```kotlin
repositories {
    mavenLocal()
}

dependencies {
    compileOnly("com.grinderwolf:slimeworldmanager-api:3.2.0")
}
```

**Maven**

```xml
<dependency>
    <groupId>com.grinderwolf</groupId>
    <artifactId>slimeworldmanager-api</artifactId>
    <version>3.2.0</version>
    <scope>provided</scope>
</dependency>
```

Add this to your `plugin.yml`, so that your plugin is loaded afterwards:

```yaml
depend: [SlimeWorldManager]
```

Then get the API:

```java
SlimePlugin swm = (SlimePlugin) Bukkit.getPluginManager().getPlugin("SlimeWorldManager");
```

## Threads

Methods starting with `async` do their work in the background, and can be called from any thread. The callbacks of their futures run on
either the main thread or a background one, so switch to the main thread yourself before using the Bukkit API:

```java
swm.asyncGenerateWorld(slimeWorld).whenComplete((world, error) ->
        Bukkit.getScheduler().runTask(plugin, () -> { /* ... */ }));
```

`generateWorld`, `saveWorld`, `unloadWorld`, `resetWorld` and `getWorldConfigs` have to be called on the main thread.
Never wait for a future there: it would wait for itself.

`loadWorld`, `createEmptyWorld`, `importWorld` and `migrateWorld` do everything on the thread they're called from. Use
their `async` versions, except while the server starts.
