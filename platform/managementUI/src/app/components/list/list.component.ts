import { AAS_OP_PREFIX_SME, AAS_TYPE_STRING, ApiService, ArtifactKind, IDSHORT_OPERATION_GET_TASK_PATH, IDSHORT_SUBMODEL_ARTIFACTS, IDSHORT_SUBMODEL_CONFIGURATION, IDSHORT_SUBMODEL_PLATFORM } from 'src/app/services/api.service';
import { Component, OnInit } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Subscription } from 'rxjs';
import { Router } from '@angular/router';
import { MatDialog } from '@angular/material/dialog';
import { EditorComponent } from '../editor/editor.component';
import { DEFAULT_UPLOAD_CHUNK, IVML_TYPE_Boolean, InputVariable, MT_metaType, MT_metaVariable, MT_varValue, Resource, ST_PROCESS, ST_RECEIVED, configMetaEntry, editorInput, primitiveDataTypes } from 'src/interfaces';
import { Utils, DataUtils } from 'src/app/services/utils.service';
import { WebsocketService } from 'src/app/websocket.service';
import { StatusCollectionService } from 'src/app/services/status-collection.service';
import { chunkInput } from '../file-upload/file-upload.component';
import { IvmlFormatterService } from 'src/app/components/services/ivml/ivml-formatter.service';
import { MatSnackBar } from '@angular/material/snack-bar';
import { ConfigExpertModeService } from '../../services/config-expert-mode.service';
import { OnlyIdPipe } from 'src/app/pipes/only-id.pipe';
import { ConfigDashboardingModeService } from 'src/app/services/config-dashboarding-mode.service';

/**
 * Information on a file being uploaded.
 */
interface FileUploadInfo {

  /**
   * File object representing the data to upload.
   */
  file: File,

  /**
   * User flag to indicate processing on this file info.
   */
  uploading: boolean

}

class RowEntry {

  idShort: any;
  logo: any;
  value: any;
  varName: any;
  varType: any;
  varValue: any;

  constructor(init?: Partial<RowEntry>) {
    Object.assign(this, init);
  }

}

@Component({
  selector: 'app-list',
  templateUrl: './list.component.html',
  styleUrls: ['./list.component.scss'],
  standalone: false
})
export class ListComponent extends Utils implements OnInit {
  //currentTab: string | null = null;
  currentTab = "";
  selectedTabIndex = 0;
  currentExpertMode = false;
  currentDashboardingMode = false;
  rawData: any;
  filteredData: any;
  varValue = "varValue"
  imgPath = "../../../assets/"
  sub: Subscription | undefined;
  uploadFileTypes = ".zip"; // suggested file extensions in browser upload dialog
  selectedType: Resource | undefined;
  private appFiles = new Map<string, FileUploadInfo>();
  meta: Resource | undefined;
  metaBackup: Resource | undefined;
  taskId: string = "";
  constructor(private router: Router,
    public http: HttpClient,
    public api: ApiService,
    public dialog: MatDialog,
    public websocketService: WebsocketService,
    public collector: StatusCollectionService,
    private snackBar: MatSnackBar,
    private onlyId: OnlyIdPipe,
    private ivmlFormatter: IvmlFormatterService, 
    public configExpertMode: ConfigExpertModeService,
    public configDashboardingMode: ConfigDashboardingModeService) {
    super();
    this.sub = websocketService.getMsgSubject().subscribe((value: any) => {
      collector.receiveStatus(JSON.parse(value))
    })
  }

  // Filter ---------------------------------------------------------------------
  // Information how the raw data for a given tab should be filtered:
  // with the metaProject or with a name of the submodelElement
  expertTabsParam = [
    { tabName: "Setup", metaProject: "TechnicalSetup", submodelElement: null },
    { tabName: "Constants", metaProject: "AllConstants", submodelElement: null },
    { tabName: "Display", metaProject: "AllTypes", submodelElement: null },
    { tabName: "Types", metaProject: "AllTypes", submodelElement: null },
    { tabName: "Dependencies", metaProject: "", submodelElement: "Dependency" },
    { tabName: "Nameplates", metaProject: null, submodelElement: "Manufacturer" },
    { tabName: "Services", metaProject: null, submodelElement: "ServiceBase" },
    { tabName: "Servers", metaProject: null, submodelElement: "Server" },
    { tabName: "Meshes", metaProject: null, submodelElement: "ServiceMesh" },
    { tabName: "Applications", metaProject: null, submodelElement: "Application" }
  ]
  defaultExpertTab = 'Setup'

  normalTabsParam = [
    { tabName: "Types", metaProject: "AllTypes", submodelElement: null },
    { tabName: "Services", metaProject: null, submodelElement: "ServiceBase" },
    { tabName: "Meshes", metaProject: null, submodelElement: "ServiceMesh" },
    { tabName: "Applications", metaProject: null, submodelElement: "Application" }
  ]
  defaultNormalTab = 'Types'

  dashboardingTabsParam = [
    { tabName: "Display", metaProject: "AllTypes", submodelElement: null },
    { tabName: "Types", metaProject: "AllTypes", submodelElement: null },
    { tabName: "Services", metaProject: null, submodelElement: "ServiceBase" },
    { tabName: "Meshes", metaProject: null, submodelElement: "ServiceMesh" },
    { tabName: "Applications", metaProject: null, submodelElement: "Application" }
  ]
  defaultdashboardingTabs = 'Display'

  // Display ---------------------------------------------------------------------
  paramToDisplay = [
    ["ver", "Version: ", ""],
    ["version", "Version: ", ""],
    ["name", "", ""],
    //["kind", "", ""],
    ["host", "Host: ", ""],
    ["globalHost", "Global host: ", ""],
    ["port", "Port: ", ""],
    ["description", "", ""],
    // ["running", "Running: ", ""],
    ["schema", "Schema: ", ""],
    ["waitingTime", "Waiting time: ", " sec"],
    ["type", "Type: ", ""],
    ["manufacturerLogo", "", ""],
    ["address", "Address: ", ""]
  ]

  async ngOnInit() {
    await this.websocketService.connectToStatusUri(this.api);
    this.populateMeta();
  }

  ngDoCheck() {
    if (this.currentExpertMode !== this.configExpertMode.expertMode
      || this.currentDashboardingMode !== this.configDashboardingMode.dashboardingMode
    ) {
      if (this.configExpertMode.expertMode) {
        this.selectedTabIndex = this.expertTabsParam.findIndex(tab => tab.tabName === this.currentTab);
        //this.currentTab = this.defaultTab;
      } else if (this.configDashboardingMode.dashboardingMode) {
        this.selectedTabIndex = this.dashboardingTabsParam.findIndex(tab => tab.tabName === this.currentTab);
        //this.currentTab = this.defaultdashboardingTabs;
        if (this.selectedTabIndex == -1) {
          this.selectedTabIndex = 0;
          this.currentTab = this.defaultdashboardingTabs;
        }
      } else {
        this.selectedTabIndex = this.normalTabsParam.findIndex(tab => tab.tabName === this.currentTab);
        if (this.selectedTabIndex == -1) {
          this.selectedTabIndex = 0;
          this.currentTab = this.defaultNormalTab;
        }
      }
      this.currentExpertMode = this.configExpertMode.expertMode;
      this.currentDashboardingMode = this.configDashboardingMode.dashboardingMode;
      this.populateMeta();
    }
  }

  private async populateMeta() {
    let defaultTab = this.defaultTab;
    const tabName = this.currentTab === '' ? defaultTab : this.currentTab;
    this.metaBackup = await this.api.getMeta();
    this.meta = this.ivmlFormatter.filterMeta(this.metaBackup, this.currentTab);
    const selectedTab = this.visibleTabs.find(tab => tab.tabName === tabName);
    if (selectedTab) {
      this.getDisplayData(selectedTab?.tabName, selectedTab?.metaProject, selectedTab?.submodelElement)
    }
  }

  public updateSelectedTab($event: { index: number; }){
      this.getDisplayData(this.visibleTabs[$event.index].tabName, this.visibleTabs[$event.index].metaProject, this.visibleTabs[$event.index].submodelElement)
  }

  public async getDisplayData(tabName: string, metaProject: string | null, submodelElement: string | null) {
    if (this.currentTab != tabName) {
      this.selectedType = undefined;
      this.currentTab = tabName;
    }
    if (this.metaBackup) {
      this.meta = this.ivmlFormatter.filterMeta(this.metaBackup, this.currentTab);
      if (this.meta && this.meta.value && this.meta.value?.length > 0) {
        // if (this.selectedType) {
        this.selectedType = this.meta.value.find(value => value.idShort == this.selectedType?.idShort)
        if (!this.selectedType) {
          this.selectedType = this.meta.value[0]; // TODO sort, select most frequent/plausible
        }
      }
    }

    await this.loadData(metaProject, submodelElement)

    // filter
    switch (this.currentTab) {
      case "Setup":
        this.filterSetup();
        break;
      case "Constants":
        this.filterConstants();
        break;
      case "Display":
      case "Types":
        this.filterTypes();
        break;
      case "Dependencies":
        this.filterDependencies();
        break;
      case "Nameplates":
        this.filterManufacturer();
        break;
      case "Meshes":
        this.filterMeshes();
        break;
      case "Services":
      case "Servers":
      case "Applications":
        this.filterServicesServersApps();
        break;
      default:
        break;
    }
  }

  public async loadData(metaProject: any, submodelElement: any) {
    if (submodelElement) {
      this.rawData = await this.api.getConfiguredElements(submodelElement);
      if (this.rawData) {
        this.filteredData = this.rawData.value
      } else {
        this.rawData = []
        this.filteredData = []
      }
    } else {
      this.rawData = await this.api.getConfiguredElements("")
      this.filteredData = this.prefilter(metaProject)
    }
    this.filteredData = DataUtils.filterMetaTemplate(this.filteredData);
  }

  /**It returns items with given metaProject */
  public prefilter(metaProject: string | null) {
    let result = []
    for (const submodelElement of this.rawData) {
      if (submodelElement.value) {
        for (const elemtSubmodelElement of submodelElement.value) {
          for (const valElemtSubmodelElement of elemtSubmodelElement.value) {
            let val = String(valElemtSubmodelElement.value);
            if (valElemtSubmodelElement.idShort == "metaProject" &&
              (val == metaProject || val.startsWith(metaProject + "Part"))) { // part check for testing models
                if (this.currentTab == 'Setup' || 
                  (this.meta?.value?.find(val => val.idShort == DataUtils.getProperty(elemtSubmodelElement.value, MT_metaType)?.value))) {
                  result.push(elemtSubmodelElement)
                }
            }
          }
        }
      }
    }
    return result;
  }

  // Filter ---------------------------------------------------------------------------

  /**
   * Filters the row data/display data for the setup category.
   */
  public filterSetup() {
    let temp: any = [];
    let val: any;
    this.filteredData = this.createRows(this.filteredData, (row, rowType) => {
      let goOn = false;
      if ((typeof rowType) == "string") {
        if (row.idShort == MT_varValue) {
          let new_rowValue = { "value": row.value }
          val = row.value
          temp.push(new_rowValue)
        }
      } else if ((typeof rowType) == "number") {
        if (row.idShort == MT_varValue) {
          val = row.value
        }
        // AAS  startup timeout
        let new_rowValue = { "value": rowType + " sec" } // TODO is it true?
        temp.push(new_rowValue)
      } else {
        goOn = true;
        /*if (row.idShort == MT_varValue) {
          val = row.value
        }*/
        this.composeValueByFilter(row, temp, this.paramToDisplay);
      }
      return goOn;
    }, rowResult => {
      if (val) { // do this only for string and number, do not override compound/array values
        rowResult.varValue = val;
      }
      rowResult.value = temp;
      temp = [];
      val = undefined;
    });
  }



  /**
   * Creates an internal table data structure for AAS JSON data.
   * 
   * @param data the AAS JSON data
   * @param rowFn customizing function to process the data per row, e.g., to store information into local variables and
   *   to add this data to the result in "resultFn"
   * @param resultFn customizing function to finalize the row result initialized with default information
   * @returns the data structure as nesting of arrays, objects and values
   */
  createRows(data: any, rowFn: (row: any, rowType: any) => boolean, resultFn: (rowResult: RowEntry) => void) {
    let result = []
    for (let tableRow of data) {
      let val: any = [];
      let varName = DataUtils.getPropertyValue(tableRow.value, MT_metaVariable) || tableRow.idShort;
      let rowEntry = new RowEntry({ idShort: tableRow.idShort, varName: varName, varValue: val });
      let rowType = DataUtils.getPropertyValue(tableRow.value, MT_metaType) //tableRow.value[0].value
      this.api.createRowValue(tableRow.value, val, true, row => {
        let result = rowFn(row, rowType);
        if (row.idShort == MT_metaType) {
          rowEntry.varType = row.value
        }
        return result;
      });
      rowEntry.varValue = val;
      resultFn(rowEntry);
      result.push(rowEntry);
    }
    return result.sort((a: { idShort: string; }, b: { idShort: string; }) => (a.idShort ?? '').localeCompare(b.idShort ?? ''));
  }

  /**
   * Filters the row data/display data for the types category.
   */
  public filterTypes() {
    let temp: any = [];
    let name: any;
    let type: any;
    this.filteredData = this.createRows(this.filteredData, (row, rowType) => {
      if (row.idShort == "name") {
        name = row.value[0].value
      }
      type = rowType;
      this.composeValueByFilter(row, temp, this.paramToDisplay);
      return true;
    }, r => {
      r.idShort = name;
      r.value = [{value: type}];
      temp = [];
    });
  }

  /**
   * Filters the row data/display data for the dependencies category.
   */
  public filterDependencies() {
    let temp: any = [];
    this.filteredData = this.createRows(this.filteredData, (row, rowType) => {
      if (row.idShort == "version") {
        let new_value = DataUtils.getPropertyValue(row.value, this.varValue);
        if (new_value != "") {
          temp.push({ "value": "Version: " + new_value })
        }
      }
      return true;
    }, rowResult => {
      rowResult.value = temp;
      temp = [];
    });
  }

  /**
   * Filters the row data/display data for the constants category.
   */
  public filterConstants() {
    let temp: any = [];
    let val: any;
    this.filteredData = this.createRows(this.filteredData, (row, rowType) => {
      if (row.idShort == this.varValue) {
        let new_rowValue = { "value": row.value };
        temp.push(new_rowValue);
        val = row.value;
      } else if (row.idShort == "metaConstant") {
        let new_rowValue = { "metaConstant": row.value };
        temp.push(new_rowValue);
      }
      return true;
    }, rowResult => {
      rowResult.value = temp;
      temp = [];
      rowResult.varValue = val
    });
  }

  /**
   * Filters the row data/display data for the meshes category.
   */
  public filterMeshes() {
    let temp: any = [];
    this.filteredData = this.createRows(this.filteredData, (row, rowType) => {
      this.composeValueByFilter(row, temp, this.paramToDisplay);
      return true;
    }, rowResult => {
      rowResult.value = temp;
      temp = [];
    });
  }

  /**
   * Filters the row data/display data for the manufacturer category.
   */
  public filterManufacturer() {
    let temp: any = [];
    let name: any;
    let logo: any = null;
    this.filteredData = this.createRows(this.filteredData, (row, rowType) => {
      if (row.idShort == "manufacturerName") {
        name = row.value[0].value
      }
      for (let param of this.paramToDisplay) {
        if (row.idShort == param[0]) {
          if (param[0] == "manufacturerLogo") {
            let logoValue = row.value[0].value
            if (logoValue !== "") {
              logo = this.imgPath + logoValue
            }
          } else if (param[0] == "address") {
            for (let val of row.value) {
              if (this.isArray(val.value) && val.value[0].value) {
                let addressValue = { "value": DataUtils.getLangStringText(val.value[0].value) }
                temp.push(addressValue)
              }
            }
          }
        }
      }
      return true;
    }, rowResult => {
      rowResult.idShort = DataUtils.getLangStringText(name);
      rowResult.logo = logo;
      rowResult.value = temp;
      temp = [];
      logo = null;
    });
  }

  /**
   * Filters the row data/display data for the services, servers and apps category.
   */
  public filterServicesServersApps() {
    let temp: any = [];
    let name: any;
    this.filteredData = this.createRows(this.filteredData, (row, rowType) => {
      if (row.idShort == "id") {
        name = row.value[0].value
      }
      this.composeValueByFilter(row, temp, this.paramToDisplay);
      return true;
    }, r => {
      r.idShort = name;
      r.value = temp;
      temp = [];
    });
  }

  /**
   * Composes a display value by filter.
   * 
   * @param value the AAS value to take as basis 
   * @param result the result array containing the lines to display
   * @param filter  the filtering idShorts
   */
  private composeValueByFilter(value: any, result: any[], filter: any[]) {
    for (let param of filter) {
      if (value.idShort == param[0]) {
        let tmp = DataUtils.getPropertyValue(value.value, this.varValue);
        let new_rowValue = { "value": param[1] + tmp + param[2] };
        result.push(new_rowValue);
      }
    }
  }

  // ---- buttons ---------------------------------------------------------------

  /**
   * Called when an edit button in a row is pressed.
   * 
   * @param item the editor row item where the button was pressed  
   */
  public edit(item: any) {
    if (this.currentTab === "Meshes") {
      this.router.navigateByUrl('flowchart/' + item.idShort);
    } else {
      let meta_entry: configMetaEntry = {
        modelType: { name: "" },
        kind: "",
        value: "",
        idShort: "value"
      };
      let editorInput: editorInput = {
        name: "value",
        type: item.varType, value: item.varValue,
        description: [{ language: '', text: '' }],
        refTo: false, multipleInputs: false, meta: meta_entry,
        isReadOnly: false, isRequired: false
      };

      if (primitiveDataTypes.includes(editorInput.type) && this.currentTab == "Constants") {
        this.getConstantValues(editorInput, item.varName, item.varValue, item.value[1].metaConstant);
      }

      let uiGroups = this.ivmlFormatter.calculateUiGroupsInf(editorInput, this.metaBackup);
      let parts = this.ivmlFormatter.partitionUiGroups(uiGroups);
      let dialogRef = this.dialog.open(EditorComponent, this.configureDialog('90%', '90%', parts));
      let component = dialogRef.componentInstance;
      editorInput.name = item.idShort;
      component.variableName = item.varName;
      component.type = editorInput;
      //component.showDropdown = false;
      component.category = this.currentTab;
      component.selectedType = this.selectedType;

      // Subscribe to dialog close event
      dialogRef.afterClosed().subscribe(result => {
        const tabName = this.currentTab === '' ? 'Setup' : this.currentTab;
        const selectedTab = this.visibleTabs.find(tab => tab.tabName === tabName);
        if (selectedTab) {
          this.getDisplayData(selectedTab?.tabName, selectedTab?.metaProject, selectedTab?.submodelElement)
        }
      });
    }
  }

  public async del(item: any) {
    if (this.currentTab === "Meshes") {
      console.log("IMPLEMENT DELETE " + JSON.stringify(item));
      //TODO this.ivmlFormatter.deleteMesh(); // needs appName
    } else {
      // Toast: upload finished
      this.snackBar.open(
        `Deleting: ${item.idShort}`,
        undefined,
        { 
          duration: 7000,
          horizontalPosition: 'center',
          verticalPosition: 'top' 
        }
      );
      await this.ivmlFormatter.deleteVariable(item.varName);

      const tabName = this.currentTab === '' ? 'Setup' : this.currentTab;
      const selectedTab = this.visibleTabs.find(tab => tab.tabName === tabName);
      if (selectedTab) {
        this.getDisplayData(selectedTab?.tabName, selectedTab?.metaProject, selectedTab?.submodelElement)
      }
    }
    // TODO feedback
  }

  /*public createMesh() {
    console.log("IMPLEMENT CREATE MESH");
    // TODO
  }*/

  /*public create() {
    //this.router.navigateByUrl("list/editor/all");
    let dialogRef = this.dialog.open(EditorComponent, this.configureDialog('90%', '90%', null));
  }*/

  public new() {
    if (this.currentTab == 'Meshes') {
      this.router.navigateByUrl("flowchart");
    } else {
      let type = this.selectedType?.idShort || "";
      let meta_entry: configMetaEntry = {
        modelType: { name: "" },
        kind: "",
        value: "",
        idShort: "value"
      };
      let editorInput: editorInput = {
        name: "value",
        type: type, value: "",
        description: [{ language: '', text: '' }],
        refTo: false, multipleInputs: false, meta: meta_entry,
        isReadOnly: false, isRequired: false
      };

      if (primitiveDataTypes.includes(editorInput.type)) {
        this.getConstantValues(editorInput, undefined, undefined, undefined);
      }

      let uiGroups = this.ivmlFormatter.calculateUiGroupsInf(editorInput, this.metaBackup);
      let parts = this.ivmlFormatter.partitionUiGroups(uiGroups);

      let dialogRef = this.dialog.open(EditorComponent, this.configureDialog('90%', '90%', parts));
      let component = dialogRef.componentInstance;
      component.category = this.currentTab;
      component.selectedType = this.selectedType;
      component.meta = this.meta;
      component.metaBackup = this.metaBackup;
      if (component.generateInputs) { // fails in tests
        component.generateInputs();
      }

      // Subscribe to dialog close event
      dialogRef.afterClosed().subscribe(result => {
        const tabName = this.currentTab === '' ? 'Setup' : this.currentTab;
        const selectedTab = this.visibleTabs.find(tab => tab.tabName === tabName);
        if (selectedTab) {
          this.getDisplayData(selectedTab?.tabName, selectedTab?.metaProject, selectedTab?.submodelElement)
        }
      });
    }
  }

  public genTemplate(appId: string) {
    let inputVariables: InputVariable[] = [];
    inputVariables.push(ApiService.createAasOperationParameter("appId", AAS_TYPE_STRING, appId));
    this.execFunctionInConfig("genAppsNoDepsAsync", inputVariables);
  }

  public isUploading(appId: string) {
    let info = this.appFiles.get(appId);
    if (info) {
      return info.uploading;
    } else {
      return false;
    }
  }

  public uploadAppFile(appId: string, file: File) {
    let info: FileUploadInfo = { file: file, uploading: true };
    this.appFiles.set(appId, info);
    chunkInput(file, DEFAULT_UPLOAD_CHUNK, (chunk, seqNr) => {
      this.api.uploadFileAsArrayBuffer(ArtifactKind.IMPLEMENTATION_ARTIFACT, seqNr, file.name, chunk);
    }, () => {
      info.uploading = false;

      // Toast: upload finished
      this.snackBar.open(
        `Upload complete: ${file.name}`,
        'Close',
        { 
          duration: 7000,
          horizontalPosition: 'center',
          verticalPosition: 'top' 
        }
      );
    });
  }

  public async genApp(appId: string) {
    let inputVariables: InputVariable[] = [];
    inputVariables.push(ApiService.createAasOperationParameter("appId", AAS_TYPE_STRING, appId));
    let fileInfo = this.appFiles.get(appId);
    let fileName = fileInfo?.file.name || '';
    this.appFiles.delete(appId);
    inputVariables.push(ApiService.createAasOperationParameter("codeFile", AAS_TYPE_STRING, fileName));
    this.execFunctionInConfig("genAppsAsync", inputVariables)
  }

  public async requestReceivedMessage(message: string, taskId: string, action: string) {
    this.collector.receiveStatus({
      description: message, 
      taskId: taskId,
      action: action,
      componentType: '',
      subDescription: '',
      deviceId: '',
      id: '',
      aliasIds: [],
      progress: 0
    });
  }

  public async execFunctionInConfig(basyxFun: string, inputVariables: InputVariable[]) {
    const response = await this.api.executeAasJsonOperation(IDSHORT_SUBMODEL_CONFIGURATION, AAS_OP_PREFIX_SME + basyxFun, inputVariables);
    let Type: string = '';
    if(response && response.outputArguments[0] && response.outputArguments[0].value) {
      this.taskId = this.onlyId.transform(response.outputArguments[0].value.value);
      let message: string = '';
      if (basyxFun == "genAppsAsync") {
        message = "Integrate the application recieved";
        Type = "Integrate application";
      } else if (basyxFun == "genAppsNoDepsAsync"){
        message = "Generate application template recieved";
        Type = "Generate template";
      }
      
      this.requestReceivedMessage(message, this.taskId, ST_RECEIVED);
    }
    let inputVariablesTask: InputVariable[] = [];
    inputVariablesTask.push(ApiService.createAasOperationParameter("taskId", AAS_TYPE_STRING, this.taskId));
    const responseTask = await this.api.executeAasJsonOperation(IDSHORT_SUBMODEL_ARTIFACTS, IDSHORT_OPERATION_GET_TASK_PATH, inputVariablesTask);
    if(responseTask && responseTask.outputArguments[0] && responseTask.outputArguments[0].value) {
      const taskPath = this.onlyId.transform(responseTask.outputArguments[0].value.value);
      if (taskPath && taskPath !== '') {
        const taskUrl = await this.api.getTaskPathUri(taskPath);
        const ws: WebsocketService = new WebsocketService();
        ws.connect(taskUrl);
        const tempSub = ws.getMsgSubject().subscribe((value: any) => {
          this.collector.receiveStatus(JSON.parse(value));
          if (value.includes('"id":"Configuration"')) {
            ws.close();
            tempSub.unsubscribe();
          }
        });
      }
    }
    return response;
  }

  /**
   * Add the name and value to the Constant type.
   * 
   * @param editorInput the editor input type
   * @param name the name of the Constant 
   * @param value the value of the Constant 
   */

  private getConstantValues(editorInput: editorInput, name: string | undefined, value: string | undefined, isConst: boolean | undefined) {
    let values = [{
      idShort: "name",
      value: name,
    }, {
      idShort: "value",
      value: !name && editorInput.type == IVML_TYPE_Boolean ? 'true' : value,
    }, {
      idShort: "isConst",
      value: !name ? 'true' : isConst,
    }];
    editorInput.value = values;
  }

  /**
   * Return the constant for html page.
   * 
   * @param item html item
   * @returns the value of the metaConstant
   */
  isConstantValue(item: any): boolean {
    let result: boolean = false;
    if (primitiveDataTypes.includes(item.varType) && item.value.length > 0) {
      let values: any[] = item.value;
      result = values.find(obj => obj.metaConstant);
    }
    return result;
  }

  /**
   * Return the list of tabs based expert or dashboarding mode.
   * 
   * @returns list of tabs
   */
  get visibleTabs() {
    if (this.configDashboardingMode.dashboardingMode) {
      return this.dashboardingTabsParam;
    }

    if (this.configExpertMode.expertMode) {
      return this.expertTabsParam;
    }

    return this.normalTabsParam;
  }

  /**
   * Return the default tab based expert mode or dashboarding mode.
   * 
   * @returns tabs
   */
  private get defaultTab() {
    if (this.configDashboardingMode.dashboardingMode) {
      return this.defaultdashboardingTabs;
    }

    if (this.configExpertMode.expertMode) {
      return this.defaultExpertTab;
    }

    return this.defaultNormalTab;
  }
}
