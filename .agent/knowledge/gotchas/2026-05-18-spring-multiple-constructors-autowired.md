# Spring component with multiple constructors needs explicit injection constructor

- **Symptom:** `@SpringBootTest` fails application startup with `BeanInstantiationException: Failed to instantiate [...] No default constructor found` for a `@Component`/`@Service` that has more than one constructor.
- **Cause:** Spring cannot infer which constructor to use when multiple constructors are present and none is marked as the injection constructor. It falls back to looking for a no-arg constructor, even when one constructor accepts valid beans.
- **Solution:** Mark the production injection constructor with `@Autowired`, and keep secondary constructors package-private/test-only where possible.
- **Discovered in:** Returns & Claims Orchestration Engine, batch 009, 2026-05-18.
- **Affects:** Spring Framework 6 / Spring Boot 3 components with multiple constructors and component scanning.
