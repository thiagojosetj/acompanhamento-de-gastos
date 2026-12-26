"""Validate PR titles offline or reconcile a verified main merge with personal Jira."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from urllib.parse import quote

REPO = "thiagojosetj/acompanhamento-de-gastos"
URL = "https://github.com/" + REPO
SITE = "tjprojects.atlassian.net"
KEY = re.compile(r"(?<![\w-])GAST-[1-9][0-9]*(?![\w-])")
SHA = re.compile(r"[0-9a-f]{40}")


class CheckError(Exception):
    pass


def require(value, message):
    if not value:
        raise CheckError(message)


def tasks(title):
    keys = list(dict.fromkeys(KEY.findall(title)))
    require(keys and "GAST-1" not in keys, "Inclua a chave da tarefa GAST no título do PR, sem usar o épico.")
    return keys


def check_event():
    # PR metadata is untrusted. Never execute it, print it or send it to Jira.
    if os.getenv("GITHUB_ACTIONS") != "true" or os.getenv("GITHUB_EVENT_NAME") != "pull_request":
        return
    pr = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_bytes())["pull_request"]
    if pr["base"]["ref"] == "main":
        tasks(pr["title"])


def run(*argv):
    process = subprocess.run(argv, encoding="utf-8", capture_output=True, timeout=60,
                             stdin=subprocess.DEVNULL, env={**os.environ, "GH_PROMPT_DISABLED": "1",
                                                            "TWG_AGENT_DEFAULTS": "1"})
    require(process.returncode == 0, f"Falha em {argv[0]}. Confira o acesso e atualize as referências locais.")
    return process.stdout.strip()


def github(path):
    return json.loads(run("gh", "api", "--hostname", "github.com", f"repos/{REPO}/{path}"))


def history(tip, count):
    rows = run("git", "--no-replace-objects", "log", "--first-parent", "--format=%H %s",
               f"-{count}", tip).splitlines()
    require(len(rows) == count, "Histórico local incompleto. Confira o clone e o período.")
    result = []
    for row in rows:
        match = re.match(r"([0-9a-f]{40}) Merge pull request #([1-9][0-9]*) ", row)
        require(match, "Commit da main sem merge padrão. Confira o intervalo manualmente.")
        result.append((int(match[2]), match[1]))
    return result


def verify_association(ci, number, head, branch):
    require(ci["head_branch"] == branch and ci["head_repository"]["full_name"] == REPO,
            "Confira a origem da execução.")
    pulls = ci["pull_requests"]
    if pulls == []:
        # GitHub can clear the associations of a run once the PR is merged.
        # Allow only a single PR ever opened from this exact repository branch.
        owner = REPO.split("/")[0]
        pulls = github(f"pulls?state=all&head={owner}:{quote(branch, safe='')}&per_page=2")
    require(isinstance(pulls, list) and len(pulls) == 1 and pulls[0]["number"] == number
            and pulls[0]["head"]["sha"] == head and pulls[0]["base"]["ref"] == "main",
            "A execução da CI não identifica este PR de forma inequívoca.")


def evidence(number, tip, expected_merge=None):
    fields = "number,title,state,baseRefName,mergeCommit,headRefOid,headRefName,statusCheckRollup"
    pr = json.loads(run("gh", "pr", "view", str(number), "--repo", "github.com/" + REPO, "--json", fields))
    require(pr["number"] == number and pr["state"] == "MERGED" and pr["baseRefName"] == "main",
            "O PR precisa estar integrado à main.")
    keys = tasks(pr["title"])
    merge, head = pr["mergeCommit"]["oid"], pr["headRefOid"]
    require(SHA.fullmatch(merge) and SHA.fullmatch(head) and expected_merge in (None, merge),
            "Identidade do merge divergente.")
    run("git", "--no-replace-objects", "merge-base", "--is-ancestor", merge, tip)
    parents = run("git", "--no-replace-objects", "rev-list", "--parents", "-1", merge).split()
    require(len(parents) == 3 and parents[0] == merge and parents[2] == head,
            "O segundo pai do merge difere da ponta do PR.")
    message = run("git", "--no-replace-objects", "log", "-1", "--format=%s%n%b", merge)
    subject, _, body = message.partition("\n")
    require(subject.startswith(f"Merge pull request #{number} ") and set(tasks(body)) == set(keys),
            "O PR ou as tarefas divergem do registro do merge.")
    checks = [c for c in pr["statusCheckRollup"] if c.get("workflowName") == "CI Gastos"
              and c.get("name") == "Portão de qualidade"]
    require(len(checks) == 1 and checks[0]["status"] == "COMPLETED" and checks[0]["conclusion"] == "SUCCESS",
            "O portão do PR precisa estar aprovado.")
    job = re.fullmatch(re.escape(URL) + r"/actions/runs/([1-9][0-9]*)/job/[1-9][0-9]*", checks[0]["detailsUrl"])
    require(job, "Execução de CI inesperada.")
    ci = github("actions/runs/" + job[1])
    require(ci["repository"]["full_name"] == REPO and ci["path"] == ".github/workflows/ci.yml"
            and ci["event"] == "pull_request" and ci["head_sha"] == head and ci["id"] == int(job[1])
            and ci["status"] == "completed" and ci["conclusion"] == "success",
            "A execução aprovada precisa corresponder à ponta integrada.")
    verify_association(ci, number, head, pr["headRefName"])
    return keys, {"url": f"{URL}/pull/{number}", "title": f"Gastos PR #{number}",
                  "summary": f"Merge {merge} na main. CI {URL}/actions/runs/{job[1]}"}


def jira(profile, *args):
    response = json.loads(run("twg", "jira", "workitem", *args, "--site", SITE, "--profile", profile,
                              "-o", "json", "--output-summary", "none"))
    require(not response.get("error") and response.get("data"), "Resposta do Jira incompleta.")
    return response["data"]


def inspect_link(profile, key, identity, proof):
    items = jira(profile, "get", key, "--remote-links")
    require(isinstance(items, list) and len(items) == 1, "Resposta ambígua na consulta da tarefa.")
    item = items[0]
    require(isinstance(item, dict) and isinstance(item["labels"], list)
            and all(isinstance(label, str) for label in item["labels"])
            and isinstance(item["remoteLinks"], list)
            and all(isinstance(link, dict) and isinstance(link.get("object"), dict)
                    and isinstance(link["object"].get("url"), str) and link["object"]["url"].strip()
                    for link in item["remoteLinks"]),
            "Confira a resposta sobre os rótulos e os vínculos da tarefa.")
    require(item["key"] == key and item["url"] == f"https://{SITE}/browse/{key}"
            and item["project"]["key"] == "GAST" and item["parent"]["key"] == "GAST-1"
            and "gastos" in item["labels"]
            and all(isinstance(item[field]["name"], str) and item[field]["name"].strip()
                    for field in ("priority", "status")),
            "Confira site, tarefa, pai, rótulo, prioridade e estado.")
    links = [link for link in item["remoteLinks"] if link.get("globalId") == identity
             or link.get("object", {}).get("url") == proof["url"]]
    if not links:
        return False
    require(len(links) == 1 and links[0].get("globalId") == identity
            and all(links[0]["object"].get(k) == v for k, v in proof.items()),
            "Vínculo diferente já presente. Confira no Jira antes de prosseguir.")
    return True


def reconcile(number, tip, profile, record=None, expected_merge=None):
    keys, proof = evidence(number, tip, expected_merge)
    if record:
        require(sorted(record) == sorted(keys), "As tarefas autorizadas devem coincidir com as do título.")
    identity = f"gastos-main-pr-{number}"
    missing = [key for key in keys if not inspect_link(profile, key, identity, proof)]
    if record:
        for key in missing:
            jira(profile, "link", "pr", "--id", key, "--target", proof["url"], "--title", proof["title"],
                 "--summary", proof["summary"], "--global-id", identity)
            require(inspect_link(profile, key, identity, proof), "O Jira não confirmou o vínculo gravado.")
    for key in keys:
        status = "confirmado" if key not in missing or record else "pendente"
        print(f"PR #{number} {key} vínculo {status}")
    return bool(record or not missing)


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--event", action="store_true", help="validar o evento local da CI")
    mode.add_argument("--title", help="conferir um título antes de abrir o PR")
    mode.add_argument("--pr", type=int, help="conferir um PR integrado")
    mode.add_argument("--recent", type=int, choices=range(1, 21), metavar="N", help="conferir os N últimos merges")
    parser.add_argument("--profile", help="nome do perfil pessoal já autorizado no twg")
    parser.add_argument("--record", nargs="+", metavar="GAST-N", help="vincular um PR às tarefas listadas")
    args = parser.parse_args()
    if args.event or args.title is not None:
        require(not args.record and not args.profile, "A conferência local não usa o Jira.")
        if args.event:
            check_event()
        else:
            tasks(args.title)
        return 0
    require(not os.getenv("CI") and not os.getenv("GITHUB_ACTIONS"), "Use a conferência do Jira fora da CI.")
    require(args.profile and re.fullmatch(r"[A-Za-z0-9][\w.-]*", args.profile), "Informe o perfil pessoal do twg.")
    require((args.pr is None or args.pr > 0) and (not args.record or args.pr), "Grave um PR por vez.")
    tip = github("branches/main")["commit"]["sha"]
    require(SHA.fullmatch(tip), "Referência main inválida.")
    pairs = history(tip, args.recent) if args.recent else [(args.pr, None)]
    result = 0
    for number, sha in pairs:
        try:
            if not reconcile(number, tip, args.profile, args.record, sha):
                result = max(1, result)
        except CheckError as error:
            if args.pr:
                raise
            print(f"PR #{number} · {error}", file=sys.stderr)
            result = 2
    return result


if __name__ == "__main__":
    try:
        sys.exit(main())
    except CheckError as error:
        print(error, file=sys.stderr)
        sys.exit(2)
    except (OSError, ValueError, LookupError, TypeError, AttributeError, subprocess.SubprocessError):
        print("Falha na leitura ou resposta incompleta. Confira as ferramentas, a conexão e os acessos.", file=sys.stderr)
        sys.exit(2)
