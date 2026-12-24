package com.wagyumon.feature.samples

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class DexSamplesTest {
    private data class Node(val id: String, val form: String, val depth: Int)
    private val root = Node("base", "normal", 0)
    private val middle = Node("mid", "regional", 1)
    private val last = Node("final", "normal", 2)
    private val sibling = Node("mid", "normal", 1)
    private val tree = listOf(root, middle, last, last, sibling)
    private fun branch(node: Node) = sampleBranch(tree, node, { it.id to it.form }, { it.depth })

    @Test fun includesBranchesInDisplayOrderWithoutDuplicateRoutes() {
        assertEquals(listOf(root, middle, last, sibling), branch(root))
    }

    @Test fun selectedFormDoesNotIncludeParentsOrSiblingForms() {
        assertEquals(listOf(middle, last), branch(middle))
        assertEquals(listOf(sibling), branch(sibling))
    }

    @Test fun standaloneSpeciesCanStillHaveSamples() {
        val alone = Node("standalone", "normal", 0)
        assertEquals(listOf(alone), branch(alone))
    }
}
