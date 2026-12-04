# Roadmap

## Etapa 1 — Fundação
- [x] Projeto Android Kotlin + Jetpack Compose.
- [x] Contratos independentes dos motores de IA.
- [x] Diagnóstico inicial de hardware e armazenamento.
- [x] Recomendação conservadora de perfil por memória.
- [x] Regras iniciais para catálogo seguro de modelos.
- [x] Base Android/Gradle, runtime ONNX e adaptador de inferência compilados em CI (execução 96); validar novamente após as mudanças mais recentes.

## Etapa 2 — Entrada e exportação de mídia
- [x] Seletor de fotos e vídeos via Storage Access Framework.
- [x] Leitura de dimensões, MIME e tamanho de imagem em I/O.
- [x] Leitura EXIF para identificar rotação e espelhamento.
- [x] Prévia limitada com aplicação das oito orientações EXIF.
- [x] Decodificação regional Android com BitmapRegionDecoder e transformação das oito orientações EXIF.
- [x] Mapeamento EXIF de regiões para coordenadas raw, com testes de cobertura.
- [ ] Testes instrumentados da transformação visual EXIF em aparelhos Android.
- [x] Escritor de bitmap para URI SAF em JPEG/PNG/WebP.
- [x] Exportador PNG em streaming do arquivo RGBA para URI SAF, sem bitmap final completo em RAM.
- [x] Prévia pós-processamento limitada a 1024 px, decodificada linha a linha do RGBA em disco.
- [x] Limpeza do documento de destino quando a exportação falha ou é cancelada.
- [ ] Teste funcional de exportação PNG em aparelhos, com arquivos grandes, EXIF e pouco armazenamento.
- [x] Planejador de tiles com testes unitários.

## Etapa 3 — Photo AI
- [x] Selecionar Real-ESRGAN x4plus FP32 ONNX como primeiro modelo fotográfico, com revisão do modelo, contrato de tensor, licença BSD-3-Clause e SHA-256 publicado.
- [x] Runtime ONNX Android com CPU/XNNPACK/NNAPI, fallback para CPU e verificação SHA-256 antes de abrir o modelo.
- [x] Pipeline sequencial em tiles com progresso, cancelamento e liberação de buffers.
- [x] Sink temporário RGBA8888 em disco, com escrita por linha.
- [x] Encoder PNG RGBA em streaming.
- [x] Decodificador regional Android, cropper e coordenador de foto.
- [x] Adaptador ONNX para Bitmap, float32 NCHW RGB/BGR e normalização configurável.
- [x] Downloader HTTPS com tamanho máximo, arquivo temporário exclusivo e ativação após SHA-256.
- [x] AI Model Hub inicial para baixar e verificar o modelo.
- [x] Teste de fumaça de inferência ONNX 4x na interface.
- [x] Fluxo de upscale fotográfico 4x conectado à exportação PNG via SAF.
- [x] Análise e prévia de imagem executadas fora da thread principal.
- [x] Cancelamento do processamento de foto na interface.
- [x] Proteções iniciais de RAM e armazenamento antes de processar.
- [ ] Validar a revisão mais recente em CI após os últimos commits.
- [ ] Validar em aparelho a fidelidade da prévia reduzida em relação ao PNG exportado.
- [ ] Executar upscale real em Redmi Pad Pro e Galaxy S23 e inspecionar o PNG resultante.
- [ ] Medir qualidade, velocidade, RAM, temperatura e artefatos nas bordas dos tiles.
- [ ] Comparar um modelo mais leve para aparelhos com menos memória.
- [ ] Exportação JPEG/WebP em streaming.

## Etapa 4 — Video AI
- [ ] Inspeção de contêiner, codecs, FPS e entrelaçamento.
- [ ] Pipeline de quadros com timestamps.
- [ ] Áudio separado e sincronismo validado.
- [ ] Processamento em segundo plano com recuperação.
- [ ] Super-resolução e restauração temporal de vídeo.

## Etapa 5 — Model Hub e distribuição
- [ ] Catálogo remoto versionado e assinado.
- [x] Download HTTPS sob demanda e validação SHA-256 antes da ativação.
- [ ] Download retomável, atualização, remoção e rollback de modelos.

## Critério de conclusão
Nenhum recurso será considerado pronto para lançamento sem compilação, teste funcional e relatório de compatibilidade em aparelhos reais.
