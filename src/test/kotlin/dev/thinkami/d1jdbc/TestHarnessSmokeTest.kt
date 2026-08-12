package dev.thinkami.d1jdbc

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll

/**
 * テスト基盤（Kotest FunSpec + kotest-property）が動くことだけを確認するスモークテスト。
 * ネットワーク・環境変数に依存しない。
 */
class TestHarnessSmokeTest : FunSpec({
    test("FunSpec が実行される") {
        (1 + 1) shouldBe 2
    }

    test("kotest-property が実行される") {
        checkAll(Arb.int()) { n ->
            (n.toLong() * 2) shouldBe (n.toLong() + n.toLong())
        }
    }
})
