---
name: unit-test-generator
description: Generate Kotlin unit tests following JUnit 5 conventions with Given/When/Then structure, backtick-style BDD naming, and parameterized tests using ArgumentsProvider. Use this skill whenever the user asks to write unit tests, create test classes, generate test cases, add test coverage, or scaffold tests for any Kotlin class, function, or extension function — even if they don't explicitly say "unit test" but mention "testing", "coverage", "verify behavior", or "add tests".
---

# Unit Test Generator

Generate high-quality Kotlin unit tests that are consistent, readable, and thorough. The tests follow JUnit 5 (Jupiter) conventions, use a BDD-style naming pattern, and lean on parameterized tests to cover a wide range of inputs with minimal boilerplate.

## Why This Style Matters

Good tests communicate intent at a glance. By combining backtick-named functions (which read like sentences) with a strict Given/When/Then comment structure, anyone reviewing the test can immediately understand what scenario is being set up, what action is being exercised, and what outcome is expected. Parameterized tests take this further — they separate the *logic of the test* from the *data it runs against*, making it trivial to add new edge cases without duplicating code.

---

## In This Project

- Tests live in `app/src/test/kotlin/`, in the same package as the code under test.
- Run one class with `./gradlew test --tests "<package>.<Class>Test"`, and everything with `./gradlew build`. Run the
  tests you wrote and report the real result.
- Before writing, check `app/build.gradle.kts` and `gradle/libs.versions.toml` for what is available. Parameterized
  tests need `junit-jupiter-params`, `runTest` needs `kotlinx-coroutines-test`, and `MockEngine` needs
  `ktor-client-mock`. If one is missing, ask before adding it to the version catalog.
- **Never call the real API in `./gradlew build`.** Pass in a small hand-written fake, or give the Ktor client a
  `MockEngine` with a saved sample response. Don't add a mocking library. Only tests tagged `real-api`, in the `realapi`
  package, call the real API; they run with `./gradlew realApiTest` and use `runBlocking` instead of `runTest`.
  The same goes for tests tagged `tool-choice`, in the `toolchoice` package, which run with
  `./gradlew toolChoiceTest`.
- Tests tagged `e2e`, in the `e2e` package, start the installed server and give it a `FakeApi` (WireMock). They run with
  `./gradlew e2eTest`, also as a part of `build`, and use `runBlocking` too. Stop the server in `@AfterEach`.
- For a tool, test at least one success and one error: assert the text of the result and `isError`, not only that
  the call returned.
- If a test shows a bug in the code, report it. Don't change the expected value to make the test pass.

---

## Test Structure

### File & Class Naming

- Test class name: `<ClassUnderTest>Test` (e.g., `NumberUtilTest`, `OrderServiceTest`).
- One test class per source class. Place it in the same package as the class under test.
- File name matches class name: `NumberUtilTest.kt`.

### Imports

Use explicit imports — no wildcards. Typical import set for a JUnit 5 test:

```kotlin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream
```

Only include imports that are actually used. If there are no parameterized tests, omit the `params` imports.

### Test Function Naming

Use Kotlin backtick syntax with a BDD-style `when … then …` pattern:

```kotlin
@Test
fun `when <action/condition> then <expected outcome>`() { ... }
```

Guidelines:
- Start with `when` describing the action or condition.
- Follow with `then` describing the expected result.
- Keep names concise but specific enough to understand without reading the body.
- Use lowercase except for proper nouns or class names.

Examples:
- `` `when add two numbers then return sum` ``
- `` `when divide by zero then throw ArithmeticException` ``
- `` `when list is empty then return zero` ``
- `` `when input is null then throw IllegalArgumentException` ``

### Given / When / Then Comments

Every test body uses three comment sections that map to Arrange / Act / Assert:

```kotlin
@Test
fun `when add two numbers then return sum`() {
    // Given
    val firstNumber = 5
    val secondNumber = 3
    val expectedSum = 8

    // When
    val actualSum = firstNumber.add(secondNumber)

    // Then
    assertEquals(expectedSum, actualSum)
}
```

- **Given** — set up inputs, mocks, and expected values.
- **When** — call the function or method under test. Assign the result to a descriptive `actual*` variable.
- **Then** — assert. Use `assertEquals`, `assertTrue`, `assertThrows`, etc. Keep assertions focused: one logical assertion per test.

If the Given section is trivial (no setup needed), you may omit it and start with When, but always keep When and Then.

### Variable Naming in Tests

- Prefix expected values with `expected` (e.g., `expectedSum`, `expectedSize`).
- Prefix actual results with `actual` (e.g., `actualSum`, `actualSize`).
- Use descriptive names that reflect the domain, not generic names like `a`, `b`, `result`.

---

## Parameterized Tests

When a function needs to be tested with multiple input combinations, use parameterized tests with a custom `ArgumentsProvider`. This keeps the test method clean and makes it easy to add new cases.

### When to Use Parameterized Tests

Use them when:
- The same assertion logic applies to many input/output pairs.
- You want to verify boundary values, negative numbers, zero, large inputs, etc.
- The test body would otherwise be duplicated with only data changes.

Don't force parameterization when:
- There are only 1-2 cases.
- Different cases require fundamentally different assertion logic.
- The setup varies significantly between cases.

### Pattern

```kotlin
@ParameterizedTest(name = "{0} + {1} = {2}")
@ArgumentsSource(AdditionArgumentsProvider::class)
fun `when add two numbers with different values then return correct sum`(
    firstNumber: Int,
    secondNumber: Int,
    expectedSum: Int,
) {
    // When
    val actualSum = firstNumber.add(secondNumber)

    // Then
    assertEquals(expectedSum, actualSum)
}
```

### ArgumentsProvider Class

Define the provider as a top-level class in the same file, after the test class:

```kotlin
class AdditionArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> {
        return Stream.of(
            Arguments.of(1, 1, 2),
            Arguments.of(5, 3, 8),
            Arguments.of(10, 20, 30),
            Arguments.of(-5, 5, 0),
            Arguments.of(-10, -20, -30),
            Arguments.of(0, 0, 0),
            Arguments.of(100, 200, 300),
        )
    }
}
```

Guidelines for `ArgumentsProvider`:
- Name it `<Scenario>ArgumentsProvider` (e.g., `AdditionArgumentsProvider`, `ValidationArgumentsProvider`).
- Place it as a top-level class at the bottom of the test file, after the test class closing brace.
- If a test class has multiple parameterized tests, create a separate provider for each.
- Include edge cases: zero, negative values, empty strings, nulls (if the function accepts them), boundary values, and large inputs.
- Use trailing commas in the `Arguments.of(...)` calls and in the `Stream.of(...)` call.
- The `name` attribute in `@ParameterizedTest` should produce human-readable test names (e.g., `"{0} + {1} = {2}"` produces `"5 + 3 = 8"`).

### The `@ParameterizedTest` name Attribute

Format the `name` string to produce readable output when tests run:

| Scenario | Name Format | Example Output |
|----------|-------------|----------------|
| Arithmetic | `"{0} + {1} = {2}"` | `5 + 3 = 8` |
| Validation | `"input ''{0}'' should be {1}"` | `input 'abc' should be false` |
| Mapping | `"{0} maps to {1}"` | `USD maps to $` |
| Exception | `"when input is {0} then throw"` | `when input is -1 then throw` |

---

## Edge Case Coverage

When generating tests, always consider and include tests for these categories:

1. **Happy path** — the normal, expected usage.
2. **Boundary values** — 0, 1, -1, `Int.MAX_VALUE`, `Int.MIN_VALUE`, empty collections, single-element collections.
3. **Negative / invalid inputs** — null (if applicable), negative numbers for quantities, blank strings.
4. **Exception cases** — inputs that should cause the function to throw. Use `assertThrows`:

```kotlin
@Test
fun `when divide by zero then throw ArithmeticException`() {
    // Given
    val dividend = 10
    val divisor = 0

    // When & Then
    assertThrows(ArithmeticException::class.java) {
        dividend.divide(divisor)
    }
}
```

5. **Symmetry / inverse operations** — if adding 5 gives 8, subtracting 5 from 8 should give 3.
6. **Idempotency** — calling the function twice with the same input should produce the same result.

---

## Testing Different Kotlin Constructs

### Extension Functions

Test them like regular functions — call the extension on a receiver:

```kotlin
@Test
fun `when add two numbers then return sum`() {
    // Given
    val firstNumber = 5
    val secondNumber = 3
    val expectedSum = 8

    // When
    val actualSum = firstNumber.add(secondNumber)

    // Then
    assertEquals(expectedSum, actualSum)
}
```

### Data Classes

Test `equals`, `hashCode`, `copy`, and `toString` if they are part of the public contract:

```kotlin
@Test
fun `when copy with modified name then return new instance with updated name`() {
    // Given
    val original = User(name = "Alice", age = 30)
    val expectedName = "Bob"

    // When
    val actualCopy = original.copy(name = expectedName)

    // Then
    assertEquals(expectedName, actualCopy.name)
    assertEquals(original.age, actualCopy.age)
}
```

### Sealed Classes / Interfaces

Test each subtype independently. Use `when` exhaustiveness to ensure all branches are covered.

### Suspend Functions

Use `runTest` from `kotlinx-coroutines-test`, with a fake instead of the real dependency:

```kotlin
@Test
fun `when find airport by known code then return its name`() = runTest {
    // Given
    val expectedName = "Budapest Liszt Ferenc International Airport"
    val source = FakeAirportSource(airports = mapOf("BUD" to expectedName))
    val finder = AirportFinder(source)

    // When
    val actualName = finder.findName("BUD")

    // Then
    assertEquals(expectedName, actualName)
}
```

### HTTP Clients

Give the client a `MockEngine`, so the test decides what the API answers and nothing leaves the machine:

```kotlin
val engine = MockEngine {
    respond(
        content = """{"errors":[]}""",
        status = HttpStatusCode.NotFound,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
    )
}
```

Cover success, 404, 429, 5xx and a timeout, and assert on `engine.requestHistory` when the requested URL matters.

---

## Complete Example

Here is a full test file demonstrating all the patterns together, based on a simple `NumberUtil` with an `add` extension function:

```kotlin
package com.example.app

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.ArgumentsProvider
import org.junit.jupiter.params.provider.ArgumentsSource
import org.junit.jupiter.params.support.ParameterDeclarations
import java.util.stream.Stream

class NumberUtilTest {

    @Test
    fun `when add two numbers then return sum`() {
        // Given
        val firstNumber = 5
        val secondNumber = 3
        val expectedSum = 8

        // When
        val actualSum = firstNumber.add(secondNumber)

        // Then
        assertEquals(expectedSum, actualSum)
    }

    @ParameterizedTest(name = "{0} + {1} = {2}")
    @ArgumentsSource(AdditionArgumentsProvider::class)
    fun `when add two numbers with different values then return correct sum`(
        firstNumber: Int,
        secondNumber: Int,
        expectedSum: Int,
    ) {
        // When
        val actualSum = firstNumber.add(secondNumber)

        // Then
        assertEquals(expectedSum, actualSum)
    }
}

class AdditionArgumentsProvider : ArgumentsProvider {

    override fun provideArguments(
        parameters: ParameterDeclarations,
        context: ExtensionContext,
    ): Stream<out Arguments> {
        return Stream.of(
            Arguments.of(1, 1, 2),
            Arguments.of(5, 3, 8),
            Arguments.of(10, 20, 30),
            Arguments.of(-5, 5, 0),
            Arguments.of(-10, -20, -30),
            Arguments.of(0, 0, 0),
            Arguments.of(100, 200, 300),
        )
    }
}
```

---

## Checklist

Before finishing, verify the generated test file satisfies all of these:

- [ ] Class named `<ClassUnderTest>Test`
- [ ] No wildcard imports
- [ ] Every test uses backtick naming with `when … then …`
- [ ] Every test body has `// Given`, `// When`, `// Then` comments (Given optional if trivial)
- [ ] Variables use `expected*` / `actual*` prefixes
- [ ] Happy path covered
- [ ] Edge cases covered (boundaries, zero, negatives, nulls, empty)
- [ ] Exception-throwing paths tested with `assertThrows`
- [ ] Parameterized tests used where 3+ data variations exist
- [ ] `ArgumentsProvider` classes are top-level, after the test class
- [ ] `@ParameterizedTest(name = "...")` produces readable test output
- [ ] Trailing commas on multi-line lists
- [ ] No test calls the real API, unless it is tagged `real-api` or `tool-choice`
- [ ] File compiles, the tests were run, and all assertions are meaningful (not tautological)
