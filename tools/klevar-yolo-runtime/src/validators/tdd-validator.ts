import type { BatchResult, GateResult } from "../types.js";

export function validateTdd(result: BatchResult, required: boolean): GateResult {
  if (!required) return { name: "tdd", passed: true, flags: [] };
  const flags = [];
  const tests = result.tests;
  if (!tests?.red) flags.push("MISSING_RED_EVIDENCE");
  if (!tests?.green) flags.push("MISSING_GREEN_EVIDENCE");
  if (!tests?.regression) flags.push("MISSING_REGRESSION_EVIDENCE");
  if (tests?.red && tests.red.exitCode === 0) flags.push("RED_DID_NOT_FAIL");
  if (tests?.green && tests.green.exitCode !== 0) flags.push("GREEN_DID_NOT_PASS");
  if (tests?.regression && tests.regression.exitCode !== 0) flags.push("REGRESSION_DID_NOT_PASS");
  if (containsDishonestSkip(JSON.stringify(tests ?? {}))) flags.push("DISHONEST_TEST_SKIP_LANGUAGE");
  return { name: "tdd", passed: flags.length === 0, flags };
}

function containsDishonestSkip(text: string): boolean {
  return /covered by integration|will do later|manual testing only|not enough time/i.test(text);
}
