package io.github.blackmesacanteen.idcardocr.ppocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * Compares [DbPostProcess] with PaddleOCR v3.8.0's Python `DBPostProcess` on synthetic
 * probability maps (see tools/db_postprocess_reference.py): same number of boxes, each matched
 * box with the same integer corners (and so IoU 1) and the same score.
 *
 * 在合成概率图上比较 [DbPostProcess] 与 PaddleOCR v3.8.0 的 Python `DBPostProcess`（见
 * tools/db_postprocess_reference.py）：框数量相同，每个匹配框的整数角点相同（因此 IoU 为 1）且得分相同。
 */
class DbPostProcessEquivalenceTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun loadOpenCv() = JvmOpenCv.load()
    }

    @Test
    fun `boxes match PaddleOCR on synthetic maps`() {
        @Suppress("UNCHECKED_CAST")
        val expected = MiniJson.parse(resourceFile("db-postprocess/expected.json").readText()) as Map<String, Any?>
        val post = DbPostProcess(thresh = 0.3, boxThresh = 0.6, unclipRatio = 1.5, maxCandidates = 1000)
        val ious = ArrayList<Double>()
        @Suppress("UNCHECKED_CAST")
        for (case in expected["cases"] as List<Map<String, Any?>>) {
            val name = case["map"] as String
            val map = probabilityMap("db-postprocess/$name")
            val actual = try {
                post.boxes(map, (case["destWidth"] as Double).toInt(), (case["destHeight"] as Double).toInt())
            } finally {
                map.release()
            }
            @Suppress("UNCHECKED_CAST")
            val boxes = (case["boxes"] as List<List<List<Double>>>).map { box -> box.map { Pt(it[0], it[1]) } }
            @Suppress("UNCHECKED_CAST")
            val scores = case["scores"] as List<Double>
            assertEquals("$name: number of boxes", boxes.size, actual.size)
            val unmatched = actual.toMutableList()
            boxes.forEachIndexed { i, box ->
                val best = unmatched.maxBy { iou(box, it.points) }
                val value = iou(box, best.points)
                ious.add(value)
                // Primary check: the same integer corners in the same order; the IoU in the message
                // shows how far off a mismatch is.
                // 主要检查：相同顺序的相同整数角点；消息中的 IoU 显示不匹配的程度。
                assertEquals("$name box $i (IoU $value)", box, best.points)
                assertTrue("$name box $i: IoU $value < 0.95", value >= 0.95)
                assertEquals("$name box $i: score", scores[i], best.score, 1e-4)
                unmatched.remove(best)
            }
        }
        // Reported in the test's standard output (build/test-results).
        // 输出到测试的标准输出（build/test-results）。
        println(
            "DB post-process equivalence: boxes=${ious.size} minIoU=${"%.4f".format(ious.min())} " +
                "meanIoU=${"%.4f".format(ious.average())} exact=${ious.count { it > 0.999999 }}",
        )
    }
}
