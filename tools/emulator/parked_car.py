"""Sobe o ELM327-emulator por TCP com o cenário "car" e o veículo PARADO (PID 0D = 0 km/h).

O cenário "car" do emulador devolve velocidades em rodízio (0 a 114 km/h). Com isso, o bloqueio de
segurança do app (constituição P6, FR-01-16) nunca deixaria a bateria começar. Este lançador usa o
emulador como biblioteca e só fixa a resposta de SPEED; nenhum código do emulador é copiado
(licença CC BY-NC-SA — ver specs/001-comm-lab/research.md R10).

Uso (a partir da raiz do repositório):
    tools/emulator/.venv/Scripts/python.exe tools/emulator/parked_car.py --port 35000
    ... --host 0.0.0.0     # aceitar o celular físico na mesma rede Wi-Fi
    ... --moving           # manter a velocidade variável do cenário original
"""

import argparse
import sys
import time

from elm.elm import Elm
from elm.interpreter import set_scenario

# Mesmo formato de resposta do cenário "car" (ECU do motor 7E8), com velocidade 0.
SPEED_ZERO = "<header>7E8</header><size>03</size><data>41 0D 00</data>"


def main() -> int:
    parser = argparse.ArgumentParser(description="ELM327-emulator com o carro parado")
    parser.add_argument("--port", type=int, default=35000, help="porta TCP (padrão 35000)")
    parser.add_argument("--host", default="127.0.0.1", help="interface de escuta (padrão 127.0.0.1)")
    parser.add_argument("--scenario", default="car", help="cenário do emulador (padrão car)")
    parser.add_argument("--moving", action="store_true", help="não fixar a velocidade em 0")
    args = parser.parse_args()

    emulator = Elm(batch_mode=True, net_port=args.port, net_interface=args.host)
    with emulator as session:
        while session.threadState == session.THREAD.STARTING:
            time.sleep(0.1)
        if session.threadState == session.THREAD.TERMINATED:
            print("ELM327-emulator não conseguiu iniciar.", file=sys.stderr)
            return 1
        set_scenario(session, args.scenario)
        if not args.moving:
            session.answer["SPEED"] = SPEED_ZERO
        speed = "variável" if args.moving else "0 km/h"
        print(
            f"ELM327-emulator em {args.host}:{args.port} — cenário {args.scenario}, velocidade {speed}. "
            "Ctrl+C para sair.",
            flush=True,
        )
        try:
            while session.threadState != session.THREAD.TERMINATED:
                time.sleep(0.5)
        except KeyboardInterrupt:
            pass
    return 0


if __name__ == "__main__":
    sys.exit(main())
