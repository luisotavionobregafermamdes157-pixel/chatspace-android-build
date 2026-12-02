# Chatspace Android (teste)

Este projeto compila um APK Android de teste que abre o Chatspace publicado em https://chatspace-cij7.hatchable.site.

## Compilação automática

O workflow `.github/workflows/build-apk.yml` inicia automaticamente quando há um commit na branch `main` e também pode ser iniciado manualmente em Actions.

1. Abra a aba **Actions** do repositório.
2. Escolha **Build Chatspace Android APK**.
3. Aguarde o estado verde.
4. Abra a execução concluída e descarregue o artefacto **chatspace-test-apk**.
5. Extraia o ZIP e instale `app-debug.apk` no Android. O Android poderá pedir autorização para instalar aplicações desta origem.

## Limitações da versão de teste

- É uma aplicação WebView que carrega o Chatspace online; requer Internet e não contém cópia offline do serviço.
- Câmara, microfone e seleção de ficheiros têm permissões Android implementadas.
- Partilha de ecrã Android não está garantida nesta versão: WebView não fornece por si só a integração nativa MediaProjection necessária.
- É um APK de depuração, não assinado para distribuição na Play Store.
