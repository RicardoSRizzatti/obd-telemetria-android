package io.github.ricardosrizzatti.obdtelemetria.tools.cli

import io.github.ricardosrizzatti.obdtelemetria.core.model.TestId
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BatteryPreset
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Argumentos da CLI de bancada (specs/001-comm-lab/contracts/cli.md). */
data class Args(
    val host: String = "127.0.0.1",
    val port: Int = 35000,
    val battery: Boolean = false,
    val preset: BatteryPreset = BatteryPreset.QUICK,
    val t07PerCombination: Duration? = null,
    val t08Duration: Duration? = null,
    val outDir: String = "build/commlab",
    val confirmStationary: Boolean = false,
    val help: Boolean = false,
    /** Testes a rodar (FR-01-15: sequência configurável); padrão: todos. */
    val tests: Set<TestId> = TestId.entries.toSet(),
) {
    class Invalid(
        message: String,
    ) : IllegalArgumentException(message)

    companion object {
        private val PORTS = 1..65_535
        private val T07_SECONDS = 1..3_600
        private val T08_SECONDS = 1..36_000

        const val USAGE =
            """Uso: obd-commlab [--host H] [--port P] [--battery] [--preset quick|full|gate]
                  [--t07-seconds N] [--t08-seconds N] [--out DIR] [--confirm-stationary] [--tests T01,T03]

  --host H               host TCP do adaptador/emulador (padrão 127.0.0.1)
  --port P               porta TCP (padrão 35000)
  --battery              roda a bateria T01–T09 (sem isso: só inicializa e mostra o adaptador)
  --preset X             predefinição de durações: quick, full ou gate (padrão quick)
  --t07-seconds N        duração de cada combinação do T07
  --t08-seconds N        duração do T08
  --out DIR              pasta de saída (padrão build/commlab)
  --confirm-stationary   confirma veículo parado quando a velocidade não estiver disponível
  --tests LISTA          testes a rodar, separados por vírgula (padrão: T01 a T09)"""

        fun parse(argv: List<String>): Args {
            var args = Args()
            val it = argv.iterator()
            while (it.hasNext()) {
                when (val flag = it.next()) {
                    "--host" -> args = args.copy(host = value(it, flag))
                    "--port" -> args = args.copy(port = int(value(it, flag), flag, PORTS))
                    "--battery" -> args = args.copy(battery = true)
                    "--preset" -> args = args.copy(preset = preset(value(it, flag)))
                    "--t07-seconds" -> args = args.copy(t07PerCombination = int(value(it, flag), flag, T07_SECONDS).seconds)
                    "--t08-seconds" -> args = args.copy(t08Duration = int(value(it, flag), flag, T08_SECONDS).seconds)
                    "--out" -> args = args.copy(outDir = value(it, flag))
                    "--confirm-stationary" -> args = args.copy(confirmStationary = true)
                    "--tests" -> args = args.copy(tests = tests(value(it, flag)))
                    "--help", "-h" -> args = args.copy(help = true)
                    else -> throw Invalid("opção desconhecida: $flag")
                }
            }
            return args
        }

        private fun value(
            it: Iterator<String>,
            flag: String,
        ): String = if (it.hasNext()) it.next() else throw Invalid("$flag precisa de um valor")

        private fun int(
            text: String,
            flag: String,
            range: IntRange,
        ): Int = text.toIntOrNull()?.takeIf { it in range } ?: throw Invalid("$flag inválido: $text")

        private fun tests(text: String): Set<TestId> {
            val ids = text.split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }
            if (ids.isEmpty()) throw Invalid("--tests precisa de ao menos um teste (ex.: T01,T03)")
            return ids.map { id -> TestId.entries.firstOrNull { it.name == id } ?: throw Invalid("teste desconhecido: $id") }.toSet()
        }

        private fun preset(text: String): BatteryPreset =
            BatteryPreset.entries.firstOrNull { it.name.equals(text, ignoreCase = true) }
                ?: throw Invalid("predefinição inválida: $text (use quick, full ou gate)")
    }
}
