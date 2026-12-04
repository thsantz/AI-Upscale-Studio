# AI Model Hub — catálogo

O catálogo remoto será versionado e separado do APK. O manifesto deverá conter:

| Campo | Finalidade |
|---|---|
| schemaVersion | Versão do formato do manifesto |
| modelId | Identificador estável e único |
| displayName | Nome apresentado ao usuário |
| version | Versão imutável dos pesos |
| mediaKinds | Foto, vídeo ou ambos |
| runtime | Backend e versão mínima compatível |
| architectures | ABIs suportadas |
| downloadUrl | URL HTTPS do pacote |
| sizeBytes | Tamanho esperado |
| sha256 | Hash obrigatório para validação |
| license | Nome e URL da licença |
| minAndroidSdk | API mínima exigida |
| memoryClass | Faixa de memória recomendada |
| scales | Fatores de escala suportados |
| modelFormat | onnx (formato esperado pelo runtime atual) |
| inputName / outputName | Nomes exatos dos tensores do grafo |
| tensorLayout | NCHW float32 no adaptador de imagem atual |
| channelOrder | RGB ou BGR |
| inputScale / inputBias | Normalização aplicada aos pixels de entrada |
| outputScale / outputBias | Conversão dos valores do tensor para pixels 8-bit |
| releaseChannel | stable, beta ou experimental |

## Regras de segurança
- Aceitar somente URLs HTTPS.
- Validar tamanho e SHA-256 antes de ativar os pesos.
- Validar nomes, layout, tipo, canais, dimensões de saída e escala do contrato de tensor antes de oferecer um modelo para processamento.
- Baixar para arquivo temporário e só então mover para a área ativa.
- Nunca executar código nativo recebido pelo catálogo.
- Pesos e configurações são dados; bibliotecas e código executável exigem atualização assinada do app.
- Permitir cancelar, retomar, remover e reverter versões.
- Mostrar licença, tamanho e requisitos antes do download.

## Estados de um modelo
not_installed → downloading → verifying → installed → update_available

Falhas de download/verificação devem manter a versão funcional anterior intacta.
