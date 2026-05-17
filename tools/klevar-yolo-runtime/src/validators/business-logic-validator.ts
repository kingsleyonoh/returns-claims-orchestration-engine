import type { Batch, BatchResult, GateResult } from "../types.js";

const BUSINESS_TAGS = new Set(["[API]", "[UI]", "[JOB]", "[INTEGRATION]", "[MODEL]", "[DB]"]);

export function validateBusinessLogic(batch: Batch, result: BatchResult): GateResult {
  const required = batch.items.some((item) => BUSINESS_TAGS.has(item.tag)) || (result.artifacts?.length ?? 0) > 0;
  if (!required) return { name: "business-logic", passed: true, flags: [] };
  const flags = [];
  const evidence = result.businessLogic;
  if (!evidence) flags.push("MISSING_BUSINESS_LOGIC_EVIDENCE");
  if (evidence && !evidence.rule) flags.push("BUSINESS_LOGIC_RULE_MISSING");
  if (evidence && !evidence.sourceOfTruth) flags.push("BUSINESS_LOGIC_SOURCE_OF_TRUTH_MISSING");
  if (evidence && !evidence.test) flags.push("BUSINESS_LOGIC_TEST_MISSING");
  if (evidence && (!Array.isArray(evidence.observablePaths) || evidence.observablePaths.length === 0)) flags.push("BUSINESS_LOGIC_OBSERVABLE_PATHS_MISSING");
  return { name: "business-logic", passed: flags.length === 0, flags };
}
