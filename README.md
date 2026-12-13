# AI Upscale Studio

Aplicativo Android modular de restauração e ampliação por IA para fotos e vídeos.

## Objetivo
Oferecer ferramentas de alta qualidade para upscale, restauração, redução de ruído e melhoria de imagem/vídeo, adaptando o processamento ao hardware disponível.

## Diretrizes do projeto
- Android nativo com Kotlin e Jetpack Compose.
- Motores independentes para fotos e vídeos.
- Execução de modelos por ONNX Runtime/NCNN, conforme compatibilidade e desempenho comprovados.
- Aceleração por GPU quando disponível, com fallback seguro para CPU.
- Processamento em blocos (tiles) e controle de memória para aparelhos variados.
- Modelos baixados sob demanda pelo AI Model Hub; não embutir grandes pesos no APK.
- Trabalhos em segundo plano, notificações, histórico e recuperação de tarefas.
- Diagnóstico técnico e progresso de processamento confiável.

## Módulos planejados
- Photo AI
- Video AI
- Face Lab
- Color Lab
- Video Restoration
- Advanced Studio
- AI Model Hub
- Histórico e diagnóstico

## Perfis
- **Ultra Quality** — prioriza qualidade, mesmo com maior tempo de processamento.
- **Smart Quality** — equilibra qualidade, memória e velocidade.
- **Manual Control** — permite ajustar modelo, escala, tiles e parâmetros disponíveis.

## Estado atual

A primeira trilha de foto já possui:
- Decodificação regional com correção das oito orientações EXIF.
- Pipeline sequencial em tiles com sobreposição, cancelamento pela interface e liberação explícita de bitmaps.
- Escrita incremental em arquivo RGBA temporário, exportação PNG em streaming via SAF e prévia reduzida de até 1024 px sem carregar o resultado completo em memória.
- Runtime ONNX Android com CPU/XNNPACK/NNAPI e fallback para CPU.
- Adaptador ONNX float32 NCHW RGB/BGR.
- AI Model Hub inicial com download HTTPS de revisão fixa e SHA-256 publicado no cartão do modelo.
- Catálogo fotográfico com Real-ESRGAN General x4v3 FP32 ONNX (4x, aproximadamente 4,87 MB, BSD-3-Clause) como perfil equilibrado e Real-ESRGAN x4plus FP32 ONNX (4x, aproximadamente 67 MB, BSD-3-Clause) como referência de maior custo.
- Seleção do modelo persistida no pedido de processamento; o worker abre e valida o arquivo pelo SHA-256 e inclui a identidade do modelo no checkpoint para impedir retomada com pesos diferentes.
- Tela de teste de inferência 4x e fluxo de processamento local de foto para PNG; análise/prévia fora da thread principal e pré-verificação de RAM/armazenamento.

O fluxo de foto está em validação contínua no GitHub Actions e ainda precisa de testes funcionais em aparelhos reais. Vídeo, Face Lab, processamento em segundo plano e histórico ainda estão pendentes. Não presumimos aceleração GPU/NPU sem medições no dispositivo.

## Compatibilidade
MinSdk 26 (Android 8.0), compile/target SDK 35. Os backends e recursos disponíveis variam conforme ABI, CPU, RAM, drivers e versão do Android. NNAPI é solicitado a partir do Android 8.1; XNNPACK é aceleração de CPU. Recursos avançados precisam de validação por aparelho.

## Licença
A definir.