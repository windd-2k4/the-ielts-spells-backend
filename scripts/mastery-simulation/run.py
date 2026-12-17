"""Offline synthetic experiment. Executes the real Java kernel; never starts Spring/DB.
Requires JDK 21, Maven and matplotlib. Run from any directory.
"""
import argparse
import csv
import json
import os
from pathlib import Path
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[2]


def analyze(output):
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    with (output / "curves.csv").open() as f:
        rows = list(csv.DictReader(f))
    with (output / "priority.csv").open() as f:
        priority = list(csv.DictReader(f))
    models = ["weighted-average-v1", "weighted-average-v2"]
    formats = ["SENTENCE_COMPLETION", "TRUE_FALSE_NOT_GIVEN", "MULTIPLE_CHOICE"]
    scenarios = list(dict.fromkeys(r["scenario"] for r in rows))
    for scenario in scenarios:
        fig, axes = plt.subplots(1, 3, figsize=(14, 4), sharey=True)
        for ax, fmt in zip(axes, formats):
            for model in models:
                data = [r for r in rows if r["scenario"] == scenario and r["format"] == fmt and r["model"] == model]
                ax.plot([int(r["presented"]) for r in data], [float(r["mean_mastery"]) for r in data], "o-", label=model)
            ax.axhline(float(data[0]["true_ability"]), color="black", linestyle="--", label="True latent ability")
            ax.set(title=fmt, xlabel="Presented questions", ylim=(0, 1))
            ax.grid(alpha=.2)
        axes[0].set_ylabel("Mean estimated mastery / true ability")
        axes[-1].legend(fontsize=8)
        fig.suptitle(scenario + " — synthetic fixed ability, 10% random blanks")
        fig.tight_layout()
        fig.savefig(output / (scenario + ".png"), dpi=160)
        plt.close(fig)
    fig, axes = plt.subplots(1, 2, figsize=(12, 4))
    for model in models:
        points = sorted({int(r["presented"]) for r in rows})
        mae = [sum(float(r["mae"]) for r in rows if r["model"] == model and int(r["presented"]) == n) / len([r for r in rows if r["model"] == model and int(r["presented"]) == n]) for n in points]
        ranks = []
        for n in points:
            data = [r for r in priority if r["model"] == model and int(r["presented"]) == n and r["weakest_top1_accuracy"]]
            ranks.append(sum(float(r["weakest_top1_accuracy"]) for r in data) / len(data) if data else float("nan"))
        axes[0].plot(points, mae, "o-", label=model)
        axes[1].plot(points, ranks, "o-", label=model)
    axes[0].set(title="MAE against latent true ability", xlabel="Presented questions", ylabel="Mean absolute error")
    axes[1].set(title="Correct weakest-component ranking (unique true minimum)", xlabel="Presented questions", ylabel="Top-1 accuracy", ylim=(0, 1))
    for ax in axes:
        ax.grid(alpha=.2)
        ax.legend()
    fig.tight_layout()
    fig.savefig(output / "summary.png", dpi=160)
    plt.close(fig)
    lines = ["# Offline mastery simulation", "", "Real Java kernel; fixed true abilities, common random answers for both models.", "", "| Questions/type | Model | Mean MAE | Weakest top-1 | Engine priority correct |", "|---|---|---|---|---|"]
    for n in (5, 20, 50, 200):
        for model in models:
            data = [r for r in rows if r["model"] == model and int(r["presented"]) == n]
            if not data:
                continue
            rank = [r for r in priority if r["model"] == model and int(r["presented"]) == n and r["weakest_top1_accuracy"]]
            mean = lambda key: sum(float(r[key]) for r in rank) / len(rank) if rank else 0
            lines.append(f"| {n} | {model} | {sum(float(r['mae']) for r in data)/len(data):.4f} | {mean('weakest_top1_accuracy'):.1%} | {mean('engine_priority_accuracy'):.1%} |")
    lines += ["", "## Ranking by scenario at 200 presented questions/type", "", "| Scenario | Model | Weakest top-1 | Pairwise order | Engine priority |", "|---|---|---|---|---|"]
    for r in priority:
        if int(r["presented"]) == 200:
            value = lambda key: f"{float(r[key]):.1%}" if r[key] else "N/A (ties or insufficient answers)"
            lines.append(f"| {r['scenario']} | {r['model']} | {value('weakest_top1_accuracy')} | {value('pairwise_accuracy')} | {value('engine_priority_accuracy')} |")
    lines += ["", "## Limits", "", "True ability is defined here as probability of solving without guessing. Response probability is theta + (1-theta)*g. This is an assumed synthetic generator, not fitted student data. v1 tracks observed correctness, not latent ability; v2's discounted positive updates are not an unbiased correction either. No empirical calibration is claimed. Abilities are fixed, independent across formats, with uniform guessing and missing-completely-at-random blanks; there is no learning, fatigue, item difficulty, dependencies, MNAR omissions or changing option counts. Early rankings require at least two observed answers in every format; equal-ability scenarios are excluded from unique-weakest accuracy. Means across profiles do not prove individual reliability. Generator guess rates match v2 priors by construction, so this is a favorable assumption for v2, not independent model validation. Sensitivity to misspecified guessing is not measured in this default run. No production setting is tuned by this experiment."]
    (output / "report.md").write_text("\n".join(lines) + "\n", encoding="utf-8")


def analyze_engine(output):
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    with (output / "engine-priority.csv").open() as f:
        rows = list(csv.DictReader(f))
    scenarios = list(dict.fromkeys(r["scenario"] for r in rows))
    fig, axes = plt.subplots(1, len(scenarios), figsize=(14, 4), sharey=True)
    report = ["# Engine priority: old vs new", "", "Identical v2 estimates; agreement with a policy-defined oracle using known synthetic abilities, impacts and ages. This is not measured learning or band gain.", "", "| Scenario | Questions/type | Old agreement | New agreement |", "|---|---|---|---|"]
    for ax, scenario in zip(axes, scenarios):
        data = [r for r in rows if r["scenario"] == scenario]
        for field, label in [("old_policy_agreement", "Old engine (2b)"), ("new_policy_agreement", "New configured policy")]:
            ax.plot([int(r["presented"]) for r in data], [float(r[field]) for r in data], "o-", label=label)
        ax.set(title=scenario.replace("_", " "), xlabel="Presented questions / type", ylim=(0, 1))
        ax.grid(alpha=.2)
        for r in data:
            if int(r["presented"]) in (5, 20, 200):
                report.append(f"| {scenario} | {r['presented']} | {float(r['old_policy_agreement']):.1%} | {float(r['new_policy_agreement']):.1%} |")
    axes[0].set_ylabel("Policy agreement")
    axes[-1].legend()
    fig.tight_layout()
    fig.savefig(output / "engine-priority.png", dpi=160)
    plt.close(fig)
    report += ["", "The impact sensitivity case deliberately sets hypothetical weights [1,2,1]; the additional system_frequency_snapshot case uses the versioned published-corpus frequency weights. These are not measured band impacts. Review ages are synthetic fixed inputs, not a longitudinal experiment. The oracle uses the new rule by design, so advantages on review/impact show policy conformance, not empirical superiority. Both engines use the same v2 kernel; guesses match v2 assumptions. No prerequisites, content shortage, overrides, changing abilities or production workload are simulated; these are covered separately by integration tests or remain limitations."]
    (output / "engine-report.md").write_text("\n".join(report) + "\n", encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=ROOT / "target/mastery-simulation")
    parser.add_argument("--learners", type=int, default=500)
    parser.add_argument("--seed", type=int, default=20261215)
    parser.add_argument("--config", type=Path, default=Path(__file__).with_name("config.json"))
    parser.add_argument("--no-build", action="store_true")
    args = parser.parse_args()
    cp = ROOT / "target/mastery-offline-classpath.txt"
    if not args.no_build:
        subprocess.run([shutil.which("mvn") or "mvn", "-q", "-DskipTests", "test-compile", "dependency:build-classpath", "-Dmdep.outputFile=target/mastery-offline-classpath.txt"], cwd=ROOT, check=True)
    java = Path(os.environ["JAVA_HOME"]) / "bin/java.exe" if os.name == "nt" else Path(shutil.which("java") or "java")
    classpath = os.pathsep.join([str(ROOT / "target/test-classes"), str(ROOT / "target/classes"), cp.read_text().strip()])
    subprocess.run([str(java), "-cp", classpath, "com.theieltsspells.adaptivelearning.offline.MasteryOfflineSimulation", str(args.config.resolve()), str(args.output.resolve()), str(args.learners), str(args.seed)], check=True, cwd=ROOT)
    subprocess.run([str(java), "-cp", classpath, "com.theieltsspells.adaptivelearning.offline.EnginePrioritySimulation", str(args.config.resolve()), str(args.output.resolve()), str(args.learners), str(args.seed)], check=True, cwd=ROOT)
    analyze(args.output.resolve())
    analyze_engine(args.output.resolve())
    print(args.output.resolve() / "report.md")


if __name__ == "__main__":
    main()
