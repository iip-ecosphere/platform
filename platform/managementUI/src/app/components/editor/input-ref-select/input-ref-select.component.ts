import { Component, EventEmitter, Input, OnChanges, OnInit, Output } from '@angular/core';
import { Resource, editorInput, configMeta, metaTypes, DR_type, IvmlRecordValue, ResourceAttribute, MT_metaAbstract, MT_metaType, MT_varValue } from 'src/interfaces';
import { DataUtils, EditorPartition, Utils, WIDTH_CARD, WIDTH_CARD_GRID } from 'src/app/services/utils.service';
import { EditorComponent } from '../editor.component';
import { MatDialog, MatDialogRef } from '@angular/material/dialog';
import { ApiService } from 'src/app/services/api.service';
import { IvmlFormatterService } from 'src/app/components/services/ivml/ivml-formatter.service';

@Component({
    selector: 'app-input-ref-select',
    templateUrl: './input-ref-select.component.html',
    styleUrls: ['./input-ref-select.component.scss'],
    standalone: false
})
export class InputRefSelectComponent extends Utils implements OnInit {

  @Input() activeTextinput = false;
  @Input() input: editorInput = {name: '', type: '', description: [{text: '', language: ''}], refTo: true, value: undefined, isReadOnly: false, isRequired: false};
  @Input() meta: Resource | undefined;
  @Input() rows: number = -1; // unset, calculate
  @Output() saveEvent = new EventEmitter<SaveEvent>();
  @Input() applicationValue: any = null;

  textInput: string | null = null;
  isSetOf = false;
  isSequenceOf = false;
  refTo = '';
  selectRefName = '';
  references: Resource[] = [];
  selectedRef: configMeta | undefined;
  selector: boolean = false;
  parent: InputRefSelectComponent | null = null;
  dialog: MatDialogRef<InputRefSelectComponent, any> | null = null;
  actualRows : number = 2;
  selectedType: Resource | undefined;
  fieldsMeta: Resource | undefined;
  allServices: any;
  allApplications: any;

  constructor(private api: ApiService, public subDialog: MatDialog, private ivmlFormatter: IvmlFormatterService) { 
    super();
  }

  async ngOnInit() {
    let refinedTypes;
    if (this.meta) {
      const typeMeta = DataUtils.getProperty(this.meta.value!, DataUtils.stripGenericType(this.input.type));      
      if (typeMeta && this.ivmlFormatter.isAbstract(typeMeta) /*&& !this.ivmlFormatter.isMetaRef(typeMeta)*/) {
        refinedTypes = DataUtils.getRefinedTypes(typeMeta.idShort, this.meta);
        this.fieldsMeta = this.ivmlFormatter.filterMeta(this.meta, '');
        refinedTypes?.forEach(type => {
          this.fieldsMeta?.value?.push(type);
        });
      } 
    }

    if (this.fieldsMeta && this.fieldsMeta.value && this.fieldsMeta.value?.length > 0) {
      this.fieldsMeta.value = this.fieldsMeta?.value?.sort((a, b) => (a.idShort ?? '').localeCompare(b.idShort ?? ''));
      this.selectedType = this.fieldsMeta.value[0]
    }
    if (!this.selector) {
      let type = this.input.type;
      await this.init(type);
    }
  }

  /**
   * The width of the floating container in em.
   * 
   * @returns the with in em
   */
  getContainerWidth() {
    let boxesWidth = this.actualRows * WIDTH_CARD;
    let distWidth = Math.max(0, this.actualRows - 1) * WIDTH_CARD_GRID;    
    return `${boxesWidth + distWidth}em`;
  }

  /**
   * Closes the selector dialog.
   * 
   * @param save whether the selected value shall be saved or the dialog shall just be closed
   */
  closeSelector(save:boolean) {
    if (this.parent && save) {
      this.parent.selectedRef = this.selectedRef;
      this.parent.textInput = this.textInput;
      if (this.activeTextinput) {
        this.parent.addFromTextfield();
      } else {
        this.parent.addFromRef();
      }
    }
    if (this.dialog) {
      this.dialog.close();
    }
  }

  /**
   * Opens this component as a selector dialog focussing on the IVML element type in the parent IVML reference/collection.
   */
  selectElement() {
    if (this.references[0] || this.activeTextinput) {
      let parts = [{count : 1, columns : 1}] as EditorPartition[];
      let dialog = this.subDialog.open(InputRefSelectComponent, this.configureDialog('40%', '40%', parts));
      let comp = dialog.componentInstance;
      // transfer relevant values
      comp.selector = true;
      comp.references = DataUtils.deepCopy(this.filterSelectedType()).sort((a, b) => (a.idShort ?? '').localeCompare(b.idShort ?? ''));
      comp.activeTextinput = this.activeTextinput;
      comp.input = DataUtils.deepCopy(this.input);
      // link to this as parent and record dialog for closing
      comp.parent = this;
      comp.dialog = dialog;
    }
  }

  /**
   * Filter the parent IVML reference/collection based on the selectedType.
   */
  filterSelectedType(): Resource[] {
    let result: Resource[] = [];
    if (this.selectedType) {
      for (let index = 0; index < this.references.length; index++) {
        const ref = this.references[index];
        if (ref.value) {
          let metaType = DataUtils.getPropertyValue(ref.value, MT_metaType);
          if (metaType == this.selectedType.idShort || DataUtils.checkRefinedParents(metaType, this.meta, this.selectedType)) {
            result.push(ref)
          }
        }
      }
    } else {
      result = result.concat(this.references)
    }
    
    return result;
  }

  private async init(type: string) {
    if (type) {
      if (DataUtils.isIvmlSet(type)) {
        this.isSetOf = true;
      }
      if (DataUtils.isIvmlRefTo(type)) {
        this.refTo = DataUtils.stripGenericType(DataUtils.isIvmlCollection(type) ? DataUtils.stripGenericType(type) : type);
        await this.getConfigurationType(this.refTo);
        this.activeTextinput = false;
      }
      if (DataUtils.isIvmlSequence(type)) {
        this.isSequenceOf = true;
      }
    }
    if (!this.input.value) {
      if (this.isSetOf || this.isSequenceOf) {
        this.input.value = [];
      } else {
        this.input.value = null;
      }
    }
    if (this.input.metaTypeKind == 10 || this.input.metaTypeKind == 2) {
      this.activeTextinput = false;
    }
    // auto-init rows if not given
    if (this.rows <= 0) {
      if (this.isSetOf || this.isSequenceOf) {
        this.actualRows = 2;
      } else {
        this.actualRows = 1;
      }
    }
  }

  public async getConfigurationType(type: string) {  
    let response = (await this.ivmlFormatter.getCacheType(type));

    if (response && response.value) {
      response.value = DataUtils.filterMetaTemplate(response.value);
      for (let dep of response.value) {
        if (dep.idShort && metaTypes.indexOf(dep.idShort) === -1) {
          if (type == 'MeshElement') {
            if (await this.isServiceInMesh(dep)) {
              this.updateServiceName(dep);
              this.references.push(dep);
            }
          } else {
            this.references.push(dep);
          }
        }
      }
    }
  }

  /**
   * Adds a selected value to the collection/reference value. 
   */
  public addFromRef() {
    if (this.selectedRef && this.selectedRef.idShort) {
      if (this.isSetOf || this.isSequenceOf) {
        this.input.value.push(this.getReferenceVarValue(this.selectedRef) ?? this.selectedRef.idShort);
      } else {
        this.input.value = this.getReferenceVarValue(this.selectedRef) ?? this.selectedRef.idShort;
      }
    }
  }

  /**
   * Adds a text value to the collection/reference value. 
   */
  public addFromTextfield() {
    if (this.textInput) {
      if (this.isSetOf || this.isSequenceOf) {
        this.input.value.push(this.textInput);
      } else {
        this.input.value = this.textInput;
      }
    }
  }

  public async editInputValue(editIndex: number) {
    let varName = null;
    let input = DataUtils.deepCopy(this.input);
    input.value = this.input.value[editIndex];
    if (input.value._type && input.value.value) { // IVMLValue -> extract
      let type = input.value._type;
      if (DataUtils.isIvmlRefTo(type)) { // we have a reference, resolve to ease UI
        varName = input.value.value;
        let data = await this.api.getConfiguredElements(DataUtils.stripGenericType(type));
        input.value = {};
        this.api.createRowValue(DataUtils.getPropertyValue(data.value, varName), input.value, false, r => true);
      } else {
        input.value = input.value.value;
      }
    }
    input.type = DataUtils.stripGenericType(input.type);
    if (input.value[DR_type]) { // override with dynamic IVML type if known
      input.type = input.value[DR_type];
    }
    let uiGroups = this.ivmlFormatter.calculateUiGroupsInf(input, this.meta);
    let parts = this.ivmlFormatter.partitionUiGroups(uiGroups);
    let dialogRef = this.subDialog.open(EditorComponent, this.configureDialog('80%', '80%', parts));
    let component = dialogRef.componentInstance;
    component.type = input;
    component.updatedIndex = editIndex ?? undefined;
    component.metaBackup = this.meta;
    component.topLevel = false;
    component.saveEvent = this.saveEvent;
    if (varName) {
      component.variableName = varName;
    }
  }

  public removeInputValue(removeIndex: number) {
    let newInputs = [];
    let index = 0;
    for (const input of this.input.value) {
      if (index != removeIndex) {
        newInputs.push(this.input.value[index]);
      }
      index++;
    }
    this.input.value = newInputs;
  }

  // public valueboxClass() {
  //   let cssclass = '';
  //   if(this.isSetOf || this.isSequenceOf) {
  //     cssclass = 'valuebox';
  //   } else {
  //     cssclass = 'singlevaluebox';
  //   }

  //   return cssclass;
  // }

  //true: left, false: right
  public moveSequenceElement(direction: boolean, index: number) {
    const inputValues = this.input.value
    if (direction) {
      if (inputValues[index - 1]) {
        const temp = inputValues[index - 1];
        inputValues[index - 1] = inputValues[index];
        inputValues[index] = temp;
      }
    } else {
      if (inputValues[index + 1]) {
        const temp = inputValues[index + 1];
        inputValues[index + 1] = inputValues[index];
        inputValues[index] = temp;
      }
    }
  }

  onChildSaveEvent(event: SaveEvent) {
    // Optionally, do something with the event first
    this.saveEvent.emit(event); // forwards to grandparent
  }

  getReferenceVarValue(reference: any): any {
    if (reference?.value) {
      let values = DataUtils.getProperty(reference.value, "name");
      if (values) {
        let varValue = DataUtils.getProperty(values.value, "varValue").value;
        if (varValue) {
          return ({name: varValue, idShort: reference.idShort, varValue: "varValue"});
        }
      } 
    }
    return reference.idShort;
  }

  private async updateServiceName(dep: any) {
    this.allServices = (await this.ivmlFormatter.getCacheType('ServiceBase'));
    this.allApplications = (await this.ivmlFormatter.getCacheType('Application'));

    let impl = DataUtils.getVarValueProperty(dep.value, 'impl');
    let name = dep.value?.find((item: { idShort: string; }) => item.idShort == 'name');
    let nameValue = name?.value?.find((item: { idShort: string; }) => item.idShort == 'varValue');
    
    // let impl = dep.value?.find((item: { idShort: string; }) => item.idShort == 'impl');
    // let implValue = impl?.value?.find((item: { idShort: string; }) => item.idShort == 'varValue');
    if (impl) {
      let service = this.allServices.value.find((item: { idShort: string; }) => item.idShort == impl);
      let serviceValue = service.value.find((item: { idShort: string; }) => item.idShort == 'name');
      let serviceName = serviceValue.value.find((item: { idShort: string; }) => item.idShort == 'varValue');
      nameValue.value = serviceName.value;
    }
    
  }

  getApplicationMesh(application: any) {
    const services = DataUtils.getPropertyValue(application.value, "services");
    const serviceId = DataUtils.getPropertyValue(services, "var_0");
    return DataUtils.getPropertyValue(serviceId, MT_varValue);
  }
  
  meshServices: any;

  private async isServiceInMesh(dep: any) : Promise<boolean> {
    if (!this.applicationValue) {
      return false;
    }
    this.allApplications = (await this.ivmlFormatter.getCacheType('Application'));
    
    const application = this.allApplications.value.find((app: any) => app.idShort == this.applicationValue["idShort"]);
    const meshName = this.getApplicationMesh(application);

    if (!this.meshServices) {
      this.meshServices = (await this.ivmlFormatter.getMeshServices(meshName, "ivmlVar"));
    }
    
    return this.meshServices.has(dep.idShort);
  }
}

export interface SaveEvent {
  index: number;
  idShort: string;
  value: IvmlRecordValue; 
  multipleInputs?: boolean;
}


