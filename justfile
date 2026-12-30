# just push <github|tangled> <branch>
push remote branch:
    {{ if remote == "tangled" { "SSH_AUTH_SOCK=" } else { "" } }} git push {{remote}} {{branch}}
