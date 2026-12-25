package assistant

import rag.Answerer
import rag.Bm25Retriever
import rag.HashingEmbedder
import rag.HybridRetriever
import rag.VectorRetriever

/** Wires the full assistant. Shared by the CLI, the endpoint and the Android app. */
fun newAssistant(built: Built, planner: spend.Planner = spend.RuleBasedPlanner()): BankingAssistant {
    val chunks = rag.Corpus.chunks()
    val retriever = HybridRetriever(listOf(Bm25Retriever(chunks), VectorRetriever(chunks, HashingEmbedder())))
    return BankingAssistant(built.ledger, Answerer(retriever), planner = planner)
}
