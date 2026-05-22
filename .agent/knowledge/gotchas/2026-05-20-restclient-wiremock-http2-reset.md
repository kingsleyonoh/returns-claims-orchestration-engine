# RestClient POSTs can trigger HTTP/2 reset errors against WireMock

- **Symptom:** WireMock-backed connector tests receive the request but Spring `RestClient` reports `ResourceAccessException` with messages like `EOF reached while reading` or `Received RST_STREAM: Stream cancelled` on POST calls.
- **Cause:** The default JDK client path used by `RestClient.builder()` can attempt HTTP/2 upgrade behavior that WireMock does not consistently handle for these local POST connector tests.
- **Solution:** For WireMock-tested optional HTTP connectors, configure the client with `new SimpleClientHttpRequestFactory()` before setting the base URL, e.g. `RestClient.builder().requestFactory(new SimpleClientHttpRequestFactory()).baseUrl(...)`.
- **Discovered in:** Returns & Claims Orchestration Engine, batch 032, 2026-05-20.
- **Affects:** Spring Boot 3.4 / Spring Web 6.2 `RestClient` POST requests exercised against WireMock 3.9.x on the JDK HTTP client path.
