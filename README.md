# Spring Boot + Redis Cache

A small product CRUD API that uses **Redis as a cache in front of an H2 database**.
Read a product once and it comes from the database; every read after that is served
from Redis until the data changes or the entry expires.

```
GET /api/product/1
      |
      v
  in Redis?  --yes-->  return it (no SQL at all)
      |
      no
      v
  query H2 --> store in Redis --> return it
```

## Running it

Redis starts automatically — `spring-boot-docker-compose` reads [`compose.yml`](compose.yml)
and launches the container for you. **Docker must be running**, that's the only prerequisite.

```bash
mvn spring-boot:run
```

| Method | Endpoint | Cache behavior |
|---|---|---|
| `POST` | `/api/product` | writes the new product into the cache |
| `GET` | `/api/product/{id}` | served from cache when present |
| `GET` | `/api/product` | **not cached** (see below) |
| `PUT` | `/api/product` | overwrites the cached copy |
| `DELETE` | `/api/product/{id}` | removes it from the cache |

## The caching annotations

All of it lives in [`ProductService`](src/main/java/com/techie/springbootrediscache/service/ProductService.java).
`@EnableCaching` on the main class is what activates them — without it they are silently ignored.

| Annotation | Behavior |
|---|---|
| `@Cacheable` | Check the cache first. On a hit, **the method body never runs**. On a miss, run it and store the result. |
| `@CachePut` | Always run the method, then store the result. Used for create/update so the cache never serves stale data. |
| `@CacheEvict` | Run the method, then remove the entry. Used for delete so a read can't return a ghost. |

The `key` is a SpEL expression: `#productId` is the method parameter, `#result.id()`
is the `id` of the returned record. The stored Redis key is `<cacheName>::<key>`,
e.g. `PRODUCT_CACHE::1`.

**`getAllProducts()` is deliberately uncached.** A cached list goes stale the moment
*any* product changes, and the per-item `@CachePut`/`@CacheEvict` above can't reach
entries hidden inside it. Caching lists correctly means evicting the whole list on
every write — easy to forget, and usually not worth it.

## Seeing what's in the cache

The satisfying way — watch every command Redis receives, live:

```bash
docker exec spring-boot-redis-cache-redis-1 redis-cli MONITOR
```

Then hit `GET /api/product/1` twice. The first read shows a `SET` (it had to fill
the cache); the second shows only a `GET` and **no SQL in your app console**. That
silence is the cache working.

Open an interactive shell to poke around:

```bash
docker exec -it spring-boot-redis-cache-redis-1 redis-cli
```

| Command | Shows |
|---|---|
| `KEYS *` | all keys (fine locally; use `SCAN 0` in production — `KEYS` blocks the server) |
| `GET PRODUCT_CACHE::1` | one cached value |
| `TTL PRODUCT_CACHE::1` | seconds until it expires (`-1` never, `-2` already gone) |
| `DBSIZE` | number of keys |
| `INFO stats` | server-wide `keyspace_hits` / `keyspace_misses` |
| `DEL PRODUCT_CACHE::1` | drop one entry — then re-read and watch the SQL come back |
| `FLUSHALL` | wipe everything |

Values are stored as JSON:

```json
{"@class":"com.techie.springbootrediscache.dto.ProductDto","id":1,"name":"Laptop","price":["java.math.BigDecimal",1200]}
```

Prefer a GUI? [RedisInsight](https://redis.io/insight/) connects to `localhost:6379`
and browses keys, values and TTLs visually.

## Hit/miss metrics

Actuator exposes real counters:

```bash
curl http://localhost:8080/actuator/caches
curl "http://localhost:8080/actuator/metrics/cache.gets?tag=result:hit"
curl "http://localhost:8080/actuator/metrics/cache.gets?tag=result:miss"
```

`cache.gets` is one metric sliced by tags — drop the tag for the total, or add
`&tag=cache:PRODUCT_CACHE` once you have more than one cache. `cache.puts` and
`cache.evictions` work the same way.

A create followed by three reads gives **3 hits, 0 misses** — not one miss, because
`@CachePut` already seeded the cache on create. That difference between `@CachePut`
and `@Cacheable` is the whole lesson in two numbers.

## Cache configuration

[`RedisConfig`](src/main/java/com/techie/springbootrediscache/config/RedisConfig.java):

- **`entryTtl(10 minutes)`** — every entry self-destructs, so stale data can't live forever.
- **`disableCachingNullValues()`** — don't cache "not found".
- **`GenericJackson2JsonRedisSerializer`** — writes the type into the JSON as `@class`,
  so any type can be cached, not just `ProductDto`.
- **`enableStatistics()`** — required for the hit/miss metrics above.
- **`initialCacheNames(...)`** — creates the cache at startup.

## Gotchas worth knowing

**Metrics are empty without `initialCacheNames`.** `RedisCacheManager` creates caches
lazily on first use, but Micrometer binds metrics only to caches that exist when the
context starts. No eager cache → `/actuator/caches` is empty and no `cache.*` metric
is ever published.

**`@class` couples the cache to your class names.** Rename or move `ProductDto` and
existing cached entries fail to deserialize until they expire. The TTL limits the blast radius.

**Redis is a hard dependency right now.** If Redis is unreachable the API fails even
though the database is fine. A `CacheErrorHandler` would let it fall back to the DB instead.

**Tests need a modern Docker API version.** Testcontainers negotiates a legacy version
that Docker Engine 29+ rejects with `Could not find a valid Docker environment`. Fixed in
[`pom.xml`](pom.xml) via a surefire `api.version` property. Running tests from an IDE
bypasses surefire — add `-Dapi.version=1.44` to the run configuration's VM options if so.
